package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.notification.entity.Notification.InvitationStatus;
import com.haazy.org.backend.notification.repository.NotificationRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.SqlTypeValue;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationInbox {
    private static final Duration BADGE_WINDOW = Duration.ofHours(24);
    private static final String VISIBLE_EVENTS = """
        from push_notifications e
        left join notification_preferences p on p.user_id = e.recipient_id
        left join chat_rooms r on e.kind = 'CHAT_INVITATION' and r.id = e.context_id
        where e.recipient_id = :recipient and (
            (e.kind = 'CHAT_INVITATION' and r.id is not null and (e.invitation_status <> 'PENDING' or
                (e.expires_at > :now and exists (
                    select 1 from chat_room_members m
                    join users sender on sender.id = m.user_id and sender.withdrawn_at is null
                    join users recipient on recipient.id = e.recipient_id and recipient.withdrawn_at is null
                    where m.chat_room_id = r.id and m.user_id = e.actor_id)))) or
            (e.kind <> 'CHAT_INVITATION' and coalesce(p.push_enabled, true) = true and
               case when e.kind = 'CHAT_MESSAGE' then coalesce(p.chat_enabled, true)
                    else coalesce(p.errand_enabled, true) end = true)
        )
        """;
    private static final String EVENT_ROWS = """
        select 'EVENT' as source, e.id, concat(e.kind, '') as type, e.context_id as target_id,
               e.invitation_status, case when e.kind = 'CHAT_INVITATION' then r.name else null end as title,
               e.created_at, e.read_at
        """ + VISIBLE_EVENTS;
    private static final String VISIBLE_NOTICES = """
        from notices n
        left join notification_preferences p on p.user_id = :recipient
        left join notice_notification_reads seen on seen.notice_id = n.id and seen.user_id = :recipient
        where coalesce(p.notice_enabled, true) = true
        """;
    private static final String NOTICE_ROWS = """
        select 'NOTICE', n.id, 'NOTICE', n.id, null, n.title, n.created_at, seen.read_at
        """ + VISIBLE_NOTICES;
    private static final String ALL_ROWS = EVENT_ROWS + " union all " + NOTICE_ROWS;
    // Each source can contribute at most size + 1 rows to the globally ordered first page.
    private static final String FIRST_PAGE_ROWS = "(" + EVENT_ROWS + " order by e.created_at desc, e.id desc limit :limit)"
            + " union all (" + NOTICE_ROWS + " order by n.created_at desc, n.id desc limit :limit)";

    private static final String LATEST_UNREAD = "select max(created_at) from ("
            + "(select e.created_at " + VISIBLE_EVENTS
            + " and e.read_at is null and e.created_at > :since order by e.created_at desc limit 1)"
            + " union all (select n.created_at " + VISIBLE_NOTICES
            + " and seen.read_at is null and n.created_at > :since order by n.created_at desc limit 1)"
            + ") latest";

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    private final NotificationRepository notifications;
    private final UserRepository users;

    public enum Source { EVENT, NOTICE }

    public record Entry(Source source, Long id, String type, Long targetId, String title,
                        InvitationStatus invitationStatus, Instant createdAt, Instant readAt) {}

    public record Page(List<Entry> content, int page, boolean hasNext, Instant newUntil) {}

    @Transactional(readOnly = true)
    public Page page(Long recipient, int page, int size) {
        var now = clock.instant();
        var args = Map.of("recipient", recipient, "limit", size + 1, "offset", (long) page * size,
                "now", utcParameter(now), "since", utcParameter(now.minus(BADGE_WINDOW)));
        String rows = page == 0 ? FIRST_PAGE_ROWS : ALL_ROWS;
        var content = jdbc.query("select * from (" + rows + ") inbox"
                        + " order by created_at desc, source desc, id desc limit :limit offset :offset",
                args, (rs, row) -> {
                    var status = rs.getString("invitation_status");
                    var readAt = rs.getTimestamp("read_at", utcCalendar());
                    return new Entry(Source.valueOf(rs.getString("source")), rs.getLong("id"),
                            rs.getString("type"), rs.getLong("target_id"), rs.getString("title"),
                            status == null ? null : InvitationStatus.valueOf(status),
                            rs.getTimestamp("created_at", utcCalendar()).toInstant(),
                            readAt == null ? null : readAt.toInstant());
                });
        Timestamp latest = jdbc.queryForObject(LATEST_UNREAD, args,
                (rs, row) -> rs.getTimestamp(1, utcCalendar()));
        return new Page(content.subList(0, Math.min(size, content.size())), page, content.size() > size,
                latest == null ? null : latest.toInstant().plus(BADGE_WINDOW));
    }

    @Transactional
    public void read(Long recipient, Source source, Long id) {
        if (source == Source.EVENT) {
            notifications.markRead(id, recipient, clock.instant());
            return;
        }
        users.findByIdForUpdate(recipient).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        jdbc.update("""
            insert into notice_notification_reads (user_id, notice_id, read_at)
            select :recipient, n.id, :now from notices n where n.id = :id and not exists (
                select 1 from notice_notification_reads where user_id = :recipient and notice_id = :id
            )
            """, Map.of("recipient", recipient, "id", id, "now", utcParameter(clock.instant())));
    }

    // The database stores UTC wall time in DATETIME, which does not carry an offset.
    private static Calendar utcCalendar() {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC"));
    }

    private static SqlTypeValue utcParameter(Instant value) {
        return (statement, index, type, name) ->
                statement.setTimestamp(index, Timestamp.from(value), utcCalendar());
    }
}

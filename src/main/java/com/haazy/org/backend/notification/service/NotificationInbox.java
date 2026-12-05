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
    private static final String EVENTS = """
        select 'EVENT' as source, e.id, concat(e.kind, '') as type, e.context_id as target_id,
               e.invitation_status, case when e.kind = 'CHAT_INVITATION' then r.name else null end as title,
               e.created_at, e.read_at
        from push_notifications e
        left join notification_preferences p on p.user_id = e.recipient_id
        left join chat_rooms r on e.kind = 'CHAT_INVITATION' and r.id = e.context_id
        where e.recipient_id = :recipient and (
            (e.kind = 'CHAT_INVITATION' and r.id is not null) or
            (e.kind <> 'CHAT_INVITATION' and coalesce(p.push_enabled, true) = true and
               case when e.kind = 'CHAT_MESSAGE' then coalesce(p.chat_enabled, true)
                    else coalesce(p.errand_enabled, true) end = true)
        )
        union all
        select 'NOTICE', n.id, 'NOTICE', n.id, null, n.title, n.created_at, seen.read_at
        from notices n
        left join notification_preferences p on p.user_id = :recipient
        left join notice_notification_reads seen on seen.notice_id = n.id and seen.user_id = :recipient
        where coalesce(p.notice_enabled, true) = true
        """;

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
        var since = clock.instant().minus(BADGE_WINDOW);
        var args = Map.of("recipient", recipient, "limit", size + 1, "offset", (long) page * size,
                "since", utcParameter(since));
        var content = jdbc.query("select * from (" + EVENTS + ") inbox"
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
        Timestamp latest = jdbc.queryForObject("select max(created_at) from (" + EVENTS
                + ") inbox where read_at is null and created_at > :since", args,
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

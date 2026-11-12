package com.haazy.org.backend.community.service;

import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.repository.UserRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
class CommunityAuthors {

    private final UserRepository users;

    String nickname(Long id) {
        return nicknames(Stream.of(id)).getOrDefault(id, User.WITHDRAWN_NICKNAME);
    }

    Map<Long, String> nicknames(Stream<Long> authorIds) {
        var ids = authorIds.collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        return users.findNicknames(ids).stream()
                .collect(
                        Collectors.toMap(
                                UserRepository.Nickname::getId,
                                UserRepository.Nickname::getNickname));
    }
}

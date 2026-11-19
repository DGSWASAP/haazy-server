package com.haazy.org.backend.errand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

class ErrandRandomPickTest {

    @Test
    void everyCandidateIsPickedWithEqualProbability() {
        List<String> candidates = List.of("a", "b", "c", "d");
        var random = new SplittableRandom(20261118L);
        Map<String, Integer> counts = new HashMap<>();
        int draws = 40_000;
        for (int i = 0; i < draws; i++) {
            counts.merge(ErrandWorkflowService.pickUniformly(candidates, random), 1, Integer::sum);
        }
        assertThat(counts).containsOnlyKeys(candidates);
        counts.values().forEach(count -> assertThat(count / (double) draws).isCloseTo(0.25, within(0.01)));
    }

    @Test
    void singleCandidateIsAlwaysPicked() {
        assertThat(ErrandWorkflowService.pickUniformly(List.of(7L), new SplittableRandom())).isEqualTo(7L);
    }
}

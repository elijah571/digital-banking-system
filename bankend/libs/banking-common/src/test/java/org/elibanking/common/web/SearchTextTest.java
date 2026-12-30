package org.elibanking.common.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SearchTextTest {

    @Test
    void aPercentSignThatWasTypedDoesNotMatchEverything() {
        assertThat(SearchText.contains(" Ada ")).isEqualTo("%ada%");
        assertThat(SearchText.contains("50%_!")).isEqualTo("%50!%!_!!%");
        assertThat(SearchText.contains("  ")).isNull();
        assertThat(SearchText.contains(null)).isNull();
        assertThat(SearchText.contains("x".repeat(500))).hasSize(102);
    }
}

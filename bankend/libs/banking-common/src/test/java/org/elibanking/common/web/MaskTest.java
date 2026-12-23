package org.elibanking.common.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MaskTest {

    @Test
    void onlyTheLastFourDigitsOfAnAccountNumberAreShown() {
        assertThat(Mask.account("0123456789")).isEqualTo("******6789");
        assertThat(Mask.account("123")).isEqualTo("****");
        assertThat(Mask.account(null)).isEqualTo("****");
        assertThat(Mask.accounts("[422] during [GET] to [http://account-service:8081/api/v1/accounts/0123456789/balance]: [no money]"))
                .isEqualTo("[422] during [GET] to [http://account-service:8081/api/v1/accounts/******6789/balance]: [no money]");
        assertThat(Mask.accounts("transaction 5f0c1234567890ab, key out-1234567890")).isEqualTo("transaction 5f0c1234567890ab, key out-1234567890");
        assertThat(Mask.accounts(null)).isNull();
    }
}

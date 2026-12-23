package com.fulfillops.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fulfillops.common.error.ApiException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class WebSupportTest {

    private static final Set<String> SORTABLE = Set.of("name");

    @Test
    void keepsSafeCorrelationId() {
        assertThat(CorrelationId.acceptOrGenerate("order-trace-01")).isEqualTo("order-trace-01");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "line\nbreak-injection", "has spaces in it"})
    void replacesUnsafeCorrelationId(String unsafe) {
        assertThat(CorrelationId.acceptOrGenerate(unsafe)).isNotEqualTo(unsafe).hasSize(36);
    }

    @Test
    void sortsByRequestedPropertyThenIdentifier() {
        Pageable pageable = PageRequests.of(2, 25, "name,desc", SORTABLE);

        assertThat(pageable.getOffset()).isEqualTo(50);
        assertThat(pageable.getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "name").and(Sort.by("id")));
    }

    @ParameterizedTest
    @CsvSource({"-1,20,name", "0,0,name", "0,101,name", "0,20,passwordHash"})
    void rejectsInvalidPageRequests(int page, int size, String sort) {
        assertThatThrownBy(() -> PageRequests.of(page, size, sort, SORTABLE)).isInstanceOf(ApiException.class);
    }

    @Test
    void mapsPageMetadata() {
        PageResponse<String> response = PageResponse.from(
                new PageImpl<>(List.of(1, 2), PageRequests.of(1, 2, "name", SORTABLE), 5), String::valueOf);

        assertThat(response).isEqualTo(new PageResponse<>(List.of("1", "2"), 1, 2, 5, 3));
    }
}

package com.fulfillops.common.web;

import com.fulfillops.common.error.ApiException;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

public final class PageRequests {

    public static final int MAX_PAGE_SIZE = 100;

    private PageRequests() {
    }

    /** Builds a bounded page request. Sort format is {@code property,asc|desc}; only allow-listed properties sort. */
    public static Pageable of(int page, int size, String sort, Set<String> sortableProperties) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("INVALID_PAGE",
                    "page must be 0 or more and size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String[] parts = sort.split(",", 2);
        if (!sortableProperties.contains(parts[0])) {
            throw ApiException.badRequest("INVALID_SORT", "Sortable properties: " + sortableProperties);
        }
        boolean descending = parts.length == 2 && parts[1].equalsIgnoreCase("desc");
        Sort order = Sort.by(descending ? Sort.Direction.DESC : Sort.Direction.ASC, parts[0]);
        // The identifier tie-breaker keeps pages stable when the sorted values are equal.
        return PageRequest.of(page, size, order.and(Sort.by("id")));
    }
}

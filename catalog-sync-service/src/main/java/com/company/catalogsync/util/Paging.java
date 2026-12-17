package com.company.catalogsync.util;

import com.company.catalogsync.exception.BusinessException;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Map;

/** page from 0, size default 50 and at most 200, sort=field,asc|desc on whitelisted fields only. */
public final class Paging {

    public static final int DEFAULT_SIZE = 50;
    public static final int MAX_SIZE = 200;

    private Paging() {
    }

    public static Pageable of(Integer page, Integer size, String sort, Map<String, String> sortable, Sort defaultSort) {
        int p = page == null ? 0 : page;
        int s = size == null ? DEFAULT_SIZE : size;
        if (p < 0 || s < 1 || s > MAX_SIZE) {
            throw new BusinessException(400, "INVALID_PAGING", "page must be >= 0 and size between 1 and " + MAX_SIZE);
        }
        Sort order = defaultSort;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            String property = sortable.get(parts[0].trim());
            if (property == null) {
                throw new BusinessException(400, "INVALID_SORT", "Cannot sort by " + parts[0] + "; allowed: " + sortable.keySet());
            }
            boolean desc = parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc");
            order = Sort.by(desc ? Sort.Direction.DESC : Sort.Direction.ASC, property);
        }
        return PageRequest.of(p, s, order);
    }
}

package com.meryem.ecommerce.controller;

import com.meryem.ecommerce.exception.InvalidRequestException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

final class Paging {

    static final String DEFAULT_PAGE = "0";
    static final String DEFAULT_SIZE = "20";
    static final Sort ID_ASC = Sort.by("id");
    static final Sort ID_DESC = ID_ASC.descending();
    private static final int MAX_SIZE = 100;

    private Paging() {
    }

    static PageRequest request(int page, int size, Sort sort) {
        if (size < 1 || size > MAX_SIZE) {
            throw new InvalidRequestException("size", "Size must be between 1 and " + MAX_SIZE);
        }
        if (page < 0 || (long) page * size > Integer.MAX_VALUE) {
            throw new InvalidRequestException("page", "Page must be nonnegative and its offset must fit in an integer");
        }
        return PageRequest.of(page, size, sort);
    }
}

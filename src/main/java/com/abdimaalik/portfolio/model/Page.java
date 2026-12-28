package com.abdimaalik.portfolio.model;

import java.util.List;

/** One page of a longer list. Pages are numbered from 0. */
public record Page<T>(List<T> items, int page, int size, long totalItems) {
}

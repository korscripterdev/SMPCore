package team.korscripterdev.smpcore.interactive;

import java.util.List;

/**
 * One page of a list. Pages are counted from 1. When the total is unknown (lists read a page at a time from the
 * database) {@link #total()} is -1 and {@link #hasNext()} comes from whether a further row exists.
 */
public record PageView(int page, int pages, int total, int perPage, boolean hasNext) {

    public static PageView of(int total, int perPage, int requested) {
        int size = Math.max(1, perPage);
        int count = Math.max(0, total);
        int pages = Math.max(1, (count + size - 1) / size);
        int page = Math.max(1, Math.min(requested, pages));
        return new PageView(page, pages, count, size, page < pages);
    }

    /** A page of a list whose length is not known; {@code hasNext} is whether at least one more row exists. */
    public static PageView open(int requested, int perPage, boolean hasNext) {
        int page = Math.max(1, requested);
        return new PageView(page, hasNext ? page + 1 : page, -1, Math.max(1, perPage), hasNext);
    }

    public boolean known() {
        return total >= 0;
    }

    public boolean hasPrevious() {
        return page > 1;
    }

    public int from() {
        return (page - 1) * perPage;
    }

    public int to() {
        return known() ? Math.min(total, page * perPage) : page * perPage;
    }

    public <T> List<T> slice(List<T> values) {
        int from = Math.min(from(), values.size());
        return values.subList(from, Math.min(values.size(), from + perPage));
    }
}

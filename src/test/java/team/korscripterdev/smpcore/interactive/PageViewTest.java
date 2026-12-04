package team.korscripterdev.smpcore.interactive;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageViewTest {

    @Test
    void clampsRequestedPageIntoRange() {
        assertEquals(1, PageView.of(25, 10, 0).page());
        assertEquals(3, PageView.of(25, 10, 99).page());
        assertEquals(3, PageView.of(25, 10, 1).pages());
    }

    @Test
    void emptyListHasOnePageAndNoArrows() {
        PageView view = PageView.of(0, 10, 1);
        assertEquals(1, view.pages());
        assertFalse(view.hasPrevious());
        assertFalse(view.hasNext());
    }

    @Test
    void firstAndLastPagesDisableTheirArrows() {
        PageView first = PageView.of(25, 10, 1);
        assertFalse(first.hasPrevious());
        assertTrue(first.hasNext());
        PageView last = PageView.of(25, 10, 3);
        assertTrue(last.hasPrevious());
        assertFalse(last.hasNext());
    }

    @Test
    void slicesTheRightEntries() {
        List<Integer> values = List.of(1, 2, 3, 4, 5, 6, 7);
        assertEquals(List.of(4, 5, 6), PageView.of(values.size(), 3, 2).slice(values));
        assertEquals(List.of(7), PageView.of(values.size(), 3, 3).slice(values));
    }

    @Test
    void openListsOnlyKnowWhetherMoreExists() {
        PageView view = PageView.open(2, 8, true);
        assertFalse(view.known());
        assertTrue(view.hasPrevious());
        assertTrue(view.hasNext());
        assertFalse(PageView.open(2, 8, false).hasNext());
    }
}

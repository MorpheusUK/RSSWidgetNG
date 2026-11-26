package com.rsswidget.ng;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.assertEquals;

public class StoreTest {
    private final Store.Post old = post("Bravo", 20);
    private final Store.Post recent = post("alpha", 30);
    private final Store.Post sameProvider = post("Alpha", 10);
    private final Store.Post undated = post("Charlie", 0);

    @Test public void sortsByPublishedDateInBothDirectionsWithUndatedLast() {
        List<Store.Post> posts = new ArrayList<>(List.of(old, undated, recent, sameProvider));
        Store.sort(posts, 0);
        assertEquals(List.of(recent, old, sameProvider, undated), posts);
        Store.sort(posts, 1);
        assertEquals(List.of(sameProvider, old, recent, undated), posts);
    }

    @Test public void groupsByProviderIgnoringCaseAndSortsEachGroupByNewest() {
        List<Store.Post> posts = new ArrayList<>(List.of(sameProvider, undated, recent, old));
        Store.sort(posts, 2);
        assertEquals(List.of(recent, sameProvider, old, undated), posts);
    }

    @Test public void convertsRefreshIntervalsIncludingManualOnly() {
        assertEquals(0, Store.intervalMinutes(0, 1));
        assertEquals(15, Store.intervalMinutes(1, 15));
        assertEquals(180, Store.intervalMinutes(2, 3));
        assertEquals(2880, Store.intervalMinutes(3, 2));
    }

    @Test public void appliesAgeAndReadFiltersBeforeSelectingLatestAndSortingForDisplay() {
        long day = 86_400_000L;
        Store.Post read = post("Read", day * 5);
        Store.Post newest = post("Zulu", day * 4);
        Store.Post next = post("Alpha", day * 3);
        Store.Post older = post("Bravo", day * 2);
        Store.Post expired = post("Expired", 1);
        Store.Post undated = post("Undated", 0);
        var posts = new ArrayList<>(List.of(read, expired, older, newest, undated, next));
        assertEquals(List.of(next, newest),
                Store.filterPosts(posts, java.util.Set.of(read.url()), 2, 3, 2, day * 5));
    }

    private static Store.Post post(String provider, long date) {
        return new Store.Post("Title", "https://example.org/" + date, provider, "", date, "");
    }
}


package com.mriss.dsh.data.models;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link KeywordSorter}.
 */
public class KeywordSorterTest {

    @Test
    public void testGetInstanceReturnsSingleton() {
        KeywordSorter s1 = KeywordSorter.getInstance();
        KeywordSorter s2 = KeywordSorter.getInstance();
        assertSame(s1, s2);
    }

    @Test
    public void testCompareHigherFirst() {
        Keyword higher = new Keyword("a", 2.0);
        Keyword lower  = new Keyword("b", 1.0);
        assertTrue(KeywordSorter.getInstance().compare(higher, lower) < 0);
    }

    @Test
    public void testCompareLowerSecond() {
        Keyword higher = new Keyword("a", 2.0);
        Keyword lower  = new Keyword("b", 1.0);
        assertTrue(KeywordSorter.getInstance().compare(lower, higher) > 0);
    }

    @Test
    public void testCompareEqualScores() {
        Keyword k1 = new Keyword("a", 1.5);
        Keyword k2 = new Keyword("b", 1.5);
        assertEquals(0, KeywordSorter.getInstance().compare(k1, k2));
    }

    /** NaN orders before every finite score, as Double.compare ranks it above them. */
    @Test
    public void compare_nanScore_ordersBeforeAFiniteScore() {
        Keyword nan = new Keyword("a", Double.NaN);
        Keyword finite = new Keyword("b", 1.0);
        assertTrue(KeywordSorter.getInstance().compare(nan, finite) < 0);
        assertTrue(KeywordSorter.getInstance().compare(finite, nan) > 0);
    }

    /** Two NaN scores compare equal. */
    @Test
    public void compare_twoNanScores_areEqual() {
        Keyword k1 = new Keyword("a", Double.NaN);
        Keyword k2 = new Keyword("b", Double.NaN);
        assertEquals(0, KeywordSorter.getInstance().compare(k1, k2));
    }

    /** +0.0 orders before -0.0, as Double.compare ranks it above. */
    @Test
    public void compare_positiveZero_ordersBeforeNegativeZero() {
        Keyword positive = new Keyword("a", 0.0);
        Keyword negative = new Keyword("b", -0.0);
        assertTrue(KeywordSorter.getInstance().compare(positive, negative) < 0);
        assertTrue(KeywordSorter.getInstance().compare(negative, positive) > 0);
    }

    /**
     * A keyword with a NaN score is kept in a set ordered by this sorter. A comparator that calls
     * NaN equal to every score would drop it as a duplicate of whichever entry came first.
     */
    @Test
    public void sortedSet_keepsANanScoredKeyword() {
        TreeSet<Keyword> keywords = new TreeSet<>(KeywordSorter.getInstance());
        keywords.add(new Keyword("a", 2.0));
        keywords.add(new Keyword("b", Double.NaN));
        keywords.add(new Keyword("c", 1.0));
        assertEquals(3, keywords.size());
        assertTrue(Double.isNaN(keywords.first().getScore()));
    }
}


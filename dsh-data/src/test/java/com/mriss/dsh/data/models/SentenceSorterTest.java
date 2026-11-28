package com.mriss.dsh.data.models;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SentenceSorter}.
 */
public class SentenceSorterTest {

    @Test
    public void testGetInstanceReturnsSingleton() {
        SentenceSorter s1 = SentenceSorter.getInstance();
        SentenceSorter s2 = SentenceSorter.getInstance();
        assertSame(s1, s2);
    }

    @Test
    public void testCompareHigherFirst() {
        Sentence higher = new Sentence("a", 2.0, 1);
        Sentence lower  = new Sentence("b", 1.0, 2);
        assertTrue(SentenceSorter.getInstance().compare(higher, lower) < 0);
    }

    @Test
    public void testCompareLowerSecond() {
        Sentence higher = new Sentence("a", 2.0, 1);
        Sentence lower  = new Sentence("b", 1.0, 2);
        assertTrue(SentenceSorter.getInstance().compare(lower, higher) > 0);
    }

    @Test
    public void testCompareEqualScores() {
        Sentence s1 = new Sentence("a", 1.5, 1);
        Sentence s2 = new Sentence("b", 1.5, 2);
        assertEquals(0, SentenceSorter.getInstance().compare(s1, s2));
    }

    /** NaN orders before every finite score, as Double.compare ranks it above them. */
    @Test
    public void compare_nanScore_ordersBeforeAFiniteScore() {
        Sentence nan = new Sentence("a", Double.NaN, 1);
        Sentence finite = new Sentence("b", 1.0, 2);
        assertTrue(SentenceSorter.getInstance().compare(nan, finite) < 0);
        assertTrue(SentenceSorter.getInstance().compare(finite, nan) > 0);
    }

    /** Two NaN scores compare equal. */
    @Test
    public void compare_twoNanScores_areEqual() {
        Sentence s1 = new Sentence("a", Double.NaN, 1);
        Sentence s2 = new Sentence("b", Double.NaN, 2);
        assertEquals(0, SentenceSorter.getInstance().compare(s1, s2));
    }

    /** +0.0 orders before -0.0, as Double.compare ranks it above. */
    @Test
    public void compare_positiveZero_ordersBeforeNegativeZero() {
        Sentence positive = new Sentence("a", 0.0, 1);
        Sentence negative = new Sentence("b", -0.0, 2);
        assertTrue(SentenceSorter.getInstance().compare(positive, negative) < 0);
        assertTrue(SentenceSorter.getInstance().compare(negative, positive) > 0);
    }

    /**
     * A sentence with a NaN score is kept in a set ordered by this sorter. A comparator that
     * calls NaN equal to every score would drop it as a duplicate of whichever entry came first.
     */
    @Test
    public void sortedSet_keepsANanScoredSentence() {
        TreeSet<Sentence> sentences = new TreeSet<>(SentenceSorter.getInstance());
        sentences.add(new Sentence("a", 2.0, 1));
        sentences.add(new Sentence("b", Double.NaN, 2));
        sentences.add(new Sentence("c", 1.0, 3));
        assertEquals(3, sentences.size());
        assertTrue(Double.isNaN(sentences.first().getScore()));
    }
}


package com.mriss.dsh.data.models;

import java.util.Comparator;

/**
 * Orders keywords by descending score. A singleton: {@link #getInstance()}.
 */
public class KeywordSorter implements Comparator<Keyword> {

    private static final KeywordSorter INSTANCE = new KeywordSorter();

    private KeywordSorter() {
    }

    public static KeywordSorter getInstance() {
        return INSTANCE;
    }

    @Override
    public int compare(Keyword o1, Keyword o2) {
        return Double.compare(o2.getScore(), o1.getScore());
    }

}

package com.mriss.dsh.data.models;

import java.util.Comparator;

public class SentenceSorter implements Comparator<Sentence> {

    private static final SentenceSorter INSTANCE = new SentenceSorter();

    private SentenceSorter() {
    }

    public static SentenceSorter getInstance() {
        return INSTANCE;
    }

    @Override
    public int compare(Sentence o1, Sentence o2) {
        return Double.compare(o2.getScore(), o1.getScore());
    }

}

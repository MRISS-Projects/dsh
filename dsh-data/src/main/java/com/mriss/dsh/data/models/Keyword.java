package com.mriss.dsh.data.models;

/**
 * A keyword extracted from a document, with its relevance score. Two keywords are equal when their
 * values are; they order by descending score.
 */
public class Keyword implements Comparable<Keyword> {

    private String value;

    private double score;

    /**
     * Creates a keyword.
     *
     * @param value the keyword itself
     * @param score its relevance in the document, higher meaning more relevant
     */
    public Keyword(String value, double score) {
        this.value = value;
        this.score = score;
    }

    public String getValue() {
        return value;
    }

    public double getScore() {
        return score;
    }

    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + ((value == null) ? 0 : value.hashCode());
        return result;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        Keyword other = (Keyword) obj;
        if (value == null) {
            if (other.value != null) {
                return false;
            }
        } else if (!value.equals(other.value)) {
            return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return "Keyword [value=" + value + ", score=" + score + "]";
    }

    @Override
    public int compareTo(Keyword o) {
        return KeywordSorter.getInstance().compare(this, o);
    }

}

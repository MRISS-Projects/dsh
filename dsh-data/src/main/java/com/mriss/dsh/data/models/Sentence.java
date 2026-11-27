package com.mriss.dsh.data.models;

/**
 * A sentence extracted from a document, with its relevance score and the paragraph it belongs to.
 * Two sentences are equal when their values and paragraphs are; they order by descending score.
 */
public class Sentence implements Comparable<Sentence> {

    private String value;

    private double score;

    private int paragraph;

    /**
     * Creates a sentence.
     *
     * @param value the sentence itself
     * @param score its relevance in the document, higher meaning more relevant
     * @param paragraph the paragraph of the document it belongs to
     */
    public Sentence(String value, double score, int paragraph) {
        this.value = value;
        this.score = score;
        this.paragraph = paragraph;
    }

    public String getValue() {
        return value;
    }

    public double getScore() {
        return score;
    }

    public int getParagraph() {
        return paragraph;
    }

    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + paragraph;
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
        Sentence other = (Sentence) obj;
        if (paragraph != other.paragraph) {
            return false;
        }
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
        return "Sentence [value=" + value + ", score=" + score + ", paragraph="
                + paragraph + "]";
    }

    @Override
    public int compareTo(Sentence o) {
        return SentenceSorter.getInstance().compare(this, o);
    }

}

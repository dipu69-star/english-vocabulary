package io.github.dipu69_star.twa;

/** One vocabulary entry — the web app's 11 fields plus field 12: antonyms. */
public class Word {
    public final String w;    // English word
    public final String ipa;  // IPA transcription
    public final String bp;   // Bangla pronunciation
    public final String bn;   // Bangla meaning
    public final String pos;  // part of speech
    public final String cat;  // category id
    public final String lvl;  // Beginner / Intermediate / Advanced
    public final String def;  // English definition
    public final String ex;   // example sentence
    public final String exBn; // example in Bangla
    public final String syn;  // synonyms
    public final String ant;  // antonyms ("" when the word has no clear opposite)

    /** >= 0 when this is a personal notebook word (its LearnDb custom_words id). */
    public long customId = -1;
    /** Notebook folder for custom words ("" for library words). */
    public String folder = "";

    public Word(String[] f) {
        w = f[0]; ipa = f[1]; bp = f[2]; bn = f[3]; pos = f[4];
        cat = f[5]; lvl = f[6]; def = f[7]; ex = f[8]; exBn = f[9]; syn = f[10];
        ant = f.length >= 12 && f[11] != null ? f[11] : "";
    }
}

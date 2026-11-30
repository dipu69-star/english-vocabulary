package io.github.dipu69_star.twa;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Loads the bundled word library and mirrors the web app's search/filter logic. */
public class WordData {

    public static class Cat {
        public final String id, bn, en;
        Cat(String id, String bn, String en) { this.id = id; this.bn = bn; this.en = en; }
    }

    public static final Cat[] CATS = {
        new Cat("all", "সব শব্দ", "All"),
        new Cat("daily", "দৈনন্দিন", "Daily Life"),
        new Cat("food", "খাবার", "Food"),
        new Cat("travel", "ভ্রমণ", "Travel"),
        new Cat("education", "শিক্ষা", "Education"),
        new Cat("business", "ব্যবসা ও টাকা", "Business"),
        new Cat("health", "স্বাস্থ্য", "Health"),
        new Cat("tech", "প্রযুক্তি", "Technology"),
        new Cat("nature", "প্রকৃতি", "Nature"),
        new Cat("emotion", "আবেগ ও স্বভাব", "Emotions"),
        new Cat("family", "পরিবার ও মানুষ", "Family"),
        new Cat("work", "কর্মজীবন", "Work"),
        new Cat("advanced", "পরীক্ষা • BCS/IELTS", "Advanced"),
        new Cat("science", "বিজ্ঞান", "Science"),
        new Cat("sports", "খেলাধুলা", "Sports"),
        new Cat("politics", "রাজনীতি", "Politics"),
        new Cat("literature", "সাহিত্য", "Literature"),
        new Cat("finance", "অর্থ ও ব্যাংক", "Finance"),
        new Cat("communication", "যোগাযোগ", "Communication"),
        new Cat("social", "সামাজিক জীবন", "Social Life"),
        new Cat("academic", "একাডেমিক", "Academic"),
    };

    public static final String[] LEVELS = {"all", "Beginner", "Intermediate", "Advanced"};

    public static String catEn(String id) {
        for (Cat c : CATS) if (c.id.equals(id)) return c.en;
        return id;
    }

    public final List<Word> words = new ArrayList<>();

    public void load(Context ctx) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(
            ctx.getAssets().open("words.dat"), StandardCharsets.UTF_8));
        String line;
        while ((line = br.readLine()) != null) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\u0001", -1);
            if (f.length == 11 || f.length == 12) words.add(new Word(f));
        }
        br.close();
    }

    /** Same ranking as the web app's searchRank(): exact, prefix, contains,
     *  Bangla meaning/pronunciation, then definition. Returns null = no match. */
    private static int[] searchRank(Word w, String q, String raw) {
        String word = w.w.toLowerCase();
        if (word.equals(q)) return new int[]{0, 0, 0};
        if (word.startsWith(q)) return new int[]{1, word.length(), 0};
        int at = word.indexOf(q);
        if (at != -1) return new int[]{2, at, word.length()};
        for (String t : w.bn.split("[;,]")) {
            if (t.trim().equals(raw)) return new int[]{3, 0, 0};
        }
        if (w.bp.equals(raw)) return new int[]{3, 1, 0};
        if (w.bn.contains(raw)) return new int[]{3, 2, 0};
        if (w.bp.contains(raw)) return new int[]{3, 3, 0};
        if (w.def.toLowerCase().contains(q)) return new int[]{4, 0, 0};
        return null;
    }

    private static class Scored {
        final Word w; final int[] r;
        Scored(Word w, int[] r) { this.w = w; this.r = r; }
    }

    /** Display label with the CEFR band for a level (band mapping only — no
     *  per-word CEFR is invented): Beginner A1–A2, Intermediate B1–B2, Advanced C1. */
    public static String levelBand(String lvl) {
        if ("Beginner".equals(lvl)) return "Beginner (A1–A2)";
        if ("Intermediate".equals(lvl)) return "Intermediate (B1–B2)";
        if ("Advanced".equals(lvl)) return "Advanced (C1)";
        return lvl;
    }

    /** Mirrors the web app's filtered(): category + level + favourites, then ranked search. */
    public List<Word> filtered(String cat, String level, boolean favsOnly,
                               Set<String> favs, String query) {
        return filtered(words, cat, level, favsOnly, favs, query);
    }

    /** Same filter over an arbitrary source list (used to merge notebook words). */
    public List<Word> filtered(List<Word> source, String cat, String level, boolean favsOnly,
                               Set<String> favs, String query) {
        List<Word> base = new ArrayList<>();
        for (Word w : source) {
            if (favsOnly) {
                if (!favs.contains(w.w)) continue;
            } else if (!"all".equals(cat) && !w.cat.equals(cat)) {
                continue;
            }
            if (!"all".equals(level) && !w.lvl.equals(level)) continue;
            base.add(w);
        }
        if (query == null || query.isEmpty()) return base;
        String q = query.toLowerCase();
        List<Scored> scored = new ArrayList<>();
        for (Word w : base) {
            int[] r = searchRank(w, q, query);
            if (r != null) scored.add(new Scored(w, r));
        }
        scored.sort(Comparator.comparingInt((Scored s) -> s.r[0])
            .thenComparingInt(s -> s.r[1])
            .thenComparingInt(s -> s.r[2])
            .thenComparing(s -> s.w.w, String.CASE_INSENSITIVE_ORDER));
        List<Word> out = new ArrayList<>(scored.size());
        for (Scored s : scored) out.add(s.w);
        return out;
    }

    /** Same rule as the web app: epoch-day modulo the library size. */
    public Word wordOfTheDay() {
        if (words.isEmpty()) return null;
        long day = System.currentTimeMillis() / 86400000L;
        return words.get((int) (day % words.size()));
    }
}

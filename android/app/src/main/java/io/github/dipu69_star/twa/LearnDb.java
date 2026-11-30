package io.github.dipu69_star.twa;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * SQLite learning store: SRS progress, personal notebook words, search
 * history, recently viewed words, quiz log and per-day activity counters.
 * Epoch-day everywhere = System.currentTimeMillis() / 86400000.
 */
public class LearnDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "learn.db";
    private static final int DB_VER = 1;

    public LearnDb(Context ctx) {
        super(ctx, DB_NAME, null, DB_VER);
    }

    public static long today() {
        return System.currentTimeMillis() / 86400000L;
    }

    @Override
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE progress(word TEXT PRIMARY KEY, ease REAL DEFAULT 2.5,"
            + " intervalDays INTEGER DEFAULT 0, reps INTEGER DEFAULT 0,"
            + " dueDay INTEGER DEFAULT 0, state INTEGER DEFAULT 0)");
        d.execSQL("CREATE TABLE custom_words(id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + " word TEXT, ipa TEXT, bp TEXT, bn TEXT, pos TEXT, cat TEXT, lvl TEXT,"
            + " def TEXT, ex TEXT, exBn TEXT, syn TEXT, folder TEXT DEFAULT '')");
        d.execSQL("CREATE TABLE search_history(query TEXT, ts INTEGER)");
        d.execSQL("CREATE TABLE recent_words(word TEXT PRIMARY KEY, ts INTEGER)");
        d.execSQL("CREATE TABLE quiz_log(ts INTEGER, mode TEXT, total INTEGER, correct INTEGER)");
        d.execSQL("CREATE TABLE activity(day INTEGER PRIMARY KEY, reviews INTEGER DEFAULT 0,"
            + " learned INTEGER DEFAULT 0, quizzes INTEGER DEFAULT 0)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase d, int oldVer, int newVer) {
        // v1: nothing to migrate yet.
    }

    // ------------------------------------------------------------ progress
    public static class Prog {
        public double ease = Srs.DEFAULT_EASE;
        public int interval = 0, reps = 0, state = 0;
        public long dueDay = 0;
    }

    public Prog getProgress(String word) {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT ease, intervalDays, reps, dueDay, state FROM progress WHERE word=?",
            new String[]{word});
        Prog p = null;
        if (c.moveToFirst()) {
            p = new Prog();
            p.ease = c.getDouble(0);
            p.interval = c.getInt(1);
            p.reps = c.getInt(2);
            p.dueDay = c.getLong(3);
            p.state = c.getInt(4);
        }
        c.close();
        return p;
    }

    public boolean hasProgress(String word) {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT 1 FROM progress WHERE word=? LIMIT 1", new String[]{word});
        boolean ok = c.moveToFirst();
        c.close();
        return ok;
    }

    public void saveProgress(String word, double ease, int interval, int reps,
                             long dueDay, int state) {
        ContentValues v = new ContentValues();
        v.put("word", word);
        v.put("ease", ease);
        v.put("intervalDays", interval);
        v.put("reps", reps);
        v.put("dueDay", dueDay);
        v.put("state", state);
        getWritableDatabase().insertWithOnConflict("progress", null, v,
            SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Words learned = progress rows with at least one successful rep, or state known. */
    public int learnedCount() {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT COUNT(*) FROM progress WHERE reps > 0 OR state = 2", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    public int dueCount(long today) {
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT COUNT(*) FROM progress WHERE dueDay <= ?",
            new String[]{String.valueOf(today)});
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    public List<String> dueWordNames(long today) {
        List<String> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT word FROM progress WHERE dueDay <= ? ORDER BY dueDay ASC",
            new String[]{String.valueOf(today)});
        while (c.moveToNext()) out.add(c.getString(0));
        c.close();
        return out;
    }

    // ------------------------------------------------------------ activity
    /** Increment one activity counter ("reviews" / "learned" / "quizzes") for a day. */
    public void bump(long day, String col) {
        if (!col.equals("reviews") && !col.equals("learned") && !col.equals("quizzes")) return;
        SQLiteDatabase d = getWritableDatabase();
        d.execSQL("UPDATE activity SET " + col + " = " + col + " + 1 WHERE day = ?",
            new Object[]{day});
        Cursor c = d.rawQuery("SELECT COUNT(*) FROM activity WHERE day = ?",
            new String[]{String.valueOf(day)});
        boolean exists = c.moveToFirst() && c.getInt(0) > 0;
        c.close();
        if (!exists) {
            ContentValues v = new ContentValues();
            v.put("day", day);
            v.put(col, 1);
            d.insert("activity", null, v);
        }
    }

    /** @return {reviews, learned, quizzes} for the day (zeros when no row). */
    public int[] activityRow(long day) {
        int[] out = new int[3];
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT reviews, learned, quizzes FROM activity WHERE day = ?",
            new String[]{String.valueOf(day)});
        if (c.moveToFirst()) {
            out[0] = c.getInt(0);
            out[1] = c.getInt(1);
            out[2] = c.getInt(2);
        }
        c.close();
        return out;
    }

    /** reviews+learned totals for the last 7 days, oldest first (index 6 = today). */
    public int[] last7Activity() {
        long t = today();
        int[] out = new int[7];
        for (int i = 0; i < 7; i++) {
            int[] r = activityRow(t - (6 - i));
            out[i] = r[0] + r[1];
        }
        return out;
    }

    /** Consecutive active days ending today, or yesterday when today has none yet. */
    public int streak() {
        Set<Long> days = new HashSet<>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT day FROM activity WHERE (reviews + learned + quizzes) > 0"
                + " ORDER BY day DESC LIMIT 400", null);
        while (c.moveToNext()) days.add(c.getLong(0));
        c.close();
        long t = today();
        long start;
        if (days.contains(t)) start = t;
        else if (days.contains(t - 1)) start = t - 1;
        else return 0;
        int n = 0;
        while (days.contains(start - n)) n++;
        return n;
    }

    // ------------------------------------------------------------- quiz log
    public void logQuiz(long ts, String mode, int total, int correct) {
        ContentValues v = new ContentValues();
        v.put("ts", ts);
        v.put("mode", mode);
        v.put("total", total);
        v.put("correct", correct);
        getWritableDatabase().insert("quiz_log", null, v);
    }

    /** @return {sum of questions, sum of correct answers} across all logged quizzes. */
    public int[] quizTotals() {
        int[] out = new int[2];
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT COALESCE(SUM(total),0), COALESCE(SUM(correct),0) FROM quiz_log", null);
        if (c.moveToFirst()) {
            out[0] = c.getInt(0);
            out[1] = c.getInt(1);
        }
        c.close();
        return out;
    }

    public int quizCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM quiz_log", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    // ------------------------------------------------------- search history
    public void addSearch(String q) {
        if (q == null || q.trim().isEmpty()) return;
        q = q.trim();
        SQLiteDatabase d = getWritableDatabase();
        d.delete("search_history", "query = ?", new String[]{q});
        ContentValues v = new ContentValues();
        v.put("query", q);
        v.put("ts", System.currentTimeMillis());
        d.insert("search_history", null, v);
        d.execSQL("DELETE FROM search_history WHERE rowid NOT IN"
            + " (SELECT rowid FROM search_history ORDER BY ts DESC, rowid DESC LIMIT 12)");
    }

    public List<String> searches() {
        List<String> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT query FROM search_history ORDER BY ts DESC, rowid DESC LIMIT 12", null);
        while (c.moveToNext()) out.add(c.getString(0));
        c.close();
        return out;
    }

    public void clearSearches() {
        getWritableDatabase().delete("search_history", null, null);
    }

    // -------------------------------------------------------- recent words
    public void addRecent(String word) {
        SQLiteDatabase d = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("word", word);
        v.put("ts", System.currentTimeMillis());
        d.insertWithOnConflict("recent_words", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        d.execSQL("DELETE FROM recent_words WHERE word NOT IN"
            + " (SELECT word FROM recent_words ORDER BY ts DESC LIMIT 10)");
    }

    public List<String> recents() {
        List<String> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT word FROM recent_words ORDER BY ts DESC LIMIT 10", null);
        while (c.moveToNext()) out.add(c.getString(0));
        c.close();
        return out;
    }

    // --------------------------------------------------------- custom words
    private static ContentValues customValues(String[] f, String folder) {
        ContentValues v = new ContentValues();
        v.put("word", f[0]); v.put("ipa", f[1]); v.put("bp", f[2]); v.put("bn", f[3]);
        v.put("pos", f[4]); v.put("cat", f[5]); v.put("lvl", f[6]); v.put("def", f[7]);
        v.put("ex", f[8]); v.put("exBn", f[9]); v.put("syn", f[10]);
        v.put("folder", folder == null ? "" : folder);
        return v;
    }

    public long addCustom(String[] f, String folder) {
        return getWritableDatabase().insert("custom_words", null, customValues(f, folder));
    }

    public void updateCustom(long id, String[] f, String folder) {
        getWritableDatabase().update("custom_words", customValues(f, folder),
            "id = ?", new String[]{String.valueOf(id)});
    }

    public void deleteCustom(long id) {
        getWritableDatabase().delete("custom_words", "id = ?",
            new String[]{String.valueOf(id)});
    }

    public int customCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM custom_words", null);
        int n = c.moveToFirst() ? c.getInt(0) : 0;
        c.close();
        return n;
    }

    public List<Word> customs() {
        List<Word> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT id, word, ipa, bp, bn, pos, cat, lvl, def, ex, exBn, syn, folder"
                + " FROM custom_words ORDER BY word COLLATE NOCASE ASC", null);
        while (c.moveToNext()) {
            String[] f = new String[11];
            for (int i = 0; i < 11; i++) {
                String s = c.getString(i + 1);
                f[i] = s == null ? "" : s;
            }
            Word w = new Word(f);
            w.customId = c.getLong(0);
            String folder = c.getString(12);
            w.folder = folder == null ? "" : folder;
            out.add(w);
        }
        c.close();
        return out;
    }

    // -------------------------------------------------------- backup export
    public JSONArray progressArray() throws Exception {
        JSONArray arr = new JSONArray();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT word, ease, intervalDays, reps, dueDay, state FROM progress", null);
        while (c.moveToNext()) {
            JSONObject o = new JSONObject();
            o.put("word", c.getString(0));
            o.put("ease", c.getDouble(1));
            o.put("intervalDays", c.getInt(2));
            o.put("reps", c.getInt(3));
            o.put("dueDay", c.getLong(4));
            o.put("state", c.getInt(5));
            arr.put(o);
        }
        c.close();
        return arr;
    }

    public JSONArray customArray() throws Exception {
        JSONArray arr = new JSONArray();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT word, ipa, bp, bn, pos, cat, lvl, def, ex, exBn, syn, folder"
                + " FROM custom_words", null);
        String[] keys = {"word", "ipa", "bp", "bn", "pos", "cat", "lvl", "def", "ex", "exBn", "syn"};
        while (c.moveToNext()) {
            JSONObject o = new JSONObject();
            for (int i = 0; i < 11; i++) {
                String s = c.getString(i);
                o.put(keys[i], s == null ? "" : s);
            }
            String folder = c.getString(11);
            o.put("folder", folder == null ? "" : folder);
            arr.put(o);
        }
        c.close();
        return arr;
    }

    public JSONArray quizArray() throws Exception {
        JSONArray arr = new JSONArray();
        Cursor c = getReadableDatabase().rawQuery(
            "SELECT ts, mode, total, correct FROM quiz_log", null);
        while (c.moveToNext()) {
            JSONObject o = new JSONObject();
            o.put("ts", c.getLong(0));
            o.put("mode", c.getString(1));
            o.put("total", c.getInt(2));
            o.put("correct", c.getInt(3));
            arr.put(o);
        }
        c.close();
        return arr;
    }

    // -------------------------------------------------------- backup import
    /** Replace the progress table from a backup array (rows are validated leniently). */
    public void replaceProgress(JSONArray arr) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("progress", null, null);
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String word = o.optString("word", "");
                    if (word.isEmpty()) continue;
                    ContentValues v = new ContentValues();
                    v.put("word", word);
                    v.put("ease", o.optDouble("ease", Srs.DEFAULT_EASE));
                    v.put("intervalDays", o.optInt("intervalDays", 0));
                    v.put("reps", o.optInt("reps", 0));
                    v.put("dueDay", o.optLong("dueDay", 0));
                    v.put("state", o.optInt("state", 0));
                    d.insert("progress", null, v);
                }
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    public void replaceCustoms(JSONArray arr) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("custom_words", null, null);
            if (arr != null) {
                String[] keys = {"word", "ipa", "bp", "bn", "pos", "cat", "lvl", "def", "ex", "exBn", "syn"};
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String[] f = new String[11];
                    for (int k = 0; k < 11; k++) f[k] = o.optString(keys[k], "");
                    if (f[0].trim().isEmpty()) continue;
                    d.insert("custom_words", null, customValues(f, o.optString("folder", "")));
                }
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }

    public void replaceQuizLog(JSONArray arr) {
        SQLiteDatabase d = getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("quiz_log", null, null);
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    ContentValues v = new ContentValues();
                    v.put("ts", o.optLong("ts", 0));
                    v.put("mode", o.optString("mode", "mixed"));
                    v.put("total", o.optInt("total", 0));
                    v.put("correct", o.optInt("correct", 0));
                    d.insert("quiz_log", null, v);
                }
            }
            d.setTransactionSuccessful();
        } finally {
            d.endTransaction();
        }
    }
}

package io.github.dipu69_star.twa;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Phase 2 learning content, bundled as JSON assets and parsed lazily on
 * first use (off the UI thread): grammar topics, idioms, phrasal verbs and
 * speaking-practice dialogues. All content is original, offline, no APIs.
 */
public class Content {

    public static class GrammarTopic {
        public String titleEn, titleBn, introBn;
        public final List<String> rules = new ArrayList<>();
        public final List<String[]> examples = new ArrayList<>(); // {en, bn}
    }

    public static class Idiom {
        public String idiom, meaningBn, explanationBn, example, exampleBn;
    }

    public static class Phrasal {
        public String verb, meaningBn, example, exampleBn;
    }

    public static class Line {
        public String who, en, bn;
    }

    public static class Dialogue {
        public String titleEn, titleBn;
        public final List<Line> lines = new ArrayList<>();
    }

    public static final List<GrammarTopic> grammar = new ArrayList<>();
    public static final List<Idiom> idioms = new ArrayList<>();
    public static final List<Phrasal> phrasals = new ArrayList<>();
    public static final List<Dialogue> dialogues = new ArrayList<>();
    public static volatile boolean loaded = false;

    private static String readAsset(Context ctx, String name) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(
            ctx.getAssets().open(name), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }

    /** Blocking parse of all four assets. Idempotent; call off the UI thread. */
    public static synchronized void load(Context ctx) {
        if (loaded) return;
        try {
            JSONArray g = new JSONArray(readAsset(ctx, "grammar.json"));
            grammar.clear();
            for (int i = 0; i < g.length(); i++) {
                JSONObject o = g.getJSONObject(i);
                GrammarTopic t = new GrammarTopic();
                t.titleEn = o.optString("titleEn");
                t.titleBn = o.optString("titleBn");
                t.introBn = o.optString("introBn");
                JSONArray rs = o.optJSONArray("rules");
                if (rs != null) for (int j = 0; j < rs.length(); j++) t.rules.add(rs.optString(j));
                JSONArray es = o.optJSONArray("examples");
                if (es != null) for (int j = 0; j < es.length(); j++) {
                    JSONObject e = es.getJSONObject(j);
                    t.examples.add(new String[]{e.optString("en"), e.optString("bn")});
                }
                grammar.add(t);
            }

            JSONArray ia = new JSONArray(readAsset(ctx, "idioms.json"));
            idioms.clear();
            for (int i = 0; i < ia.length(); i++) {
                JSONObject o = ia.getJSONObject(i);
                Idiom d = new Idiom();
                d.idiom = o.optString("idiom");
                d.meaningBn = o.optString("meaningBn");
                d.explanationBn = o.optString("explanationBn");
                d.example = o.optString("example");
                d.exampleBn = o.optString("exampleBn");
                idioms.add(d);
            }

            JSONArray pa = new JSONArray(readAsset(ctx, "phrasal.json"));
            phrasals.clear();
            for (int i = 0; i < pa.length(); i++) {
                JSONObject o = pa.getJSONObject(i);
                Phrasal p = new Phrasal();
                p.verb = o.optString("verb");
                p.meaningBn = o.optString("meaningBn");
                p.example = o.optString("example");
                p.exampleBn = o.optString("exampleBn");
                phrasals.add(p);
            }

            JSONArray ca = new JSONArray(readAsset(ctx, "conversations.json"));
            dialogues.clear();
            for (int i = 0; i < ca.length(); i++) {
                JSONObject o = ca.getJSONObject(i);
                Dialogue d = new Dialogue();
                d.titleEn = o.optString("titleEn");
                d.titleBn = o.optString("titleBn");
                JSONArray ls = o.optJSONArray("lines");
                if (ls != null) for (int j = 0; j < ls.length(); j++) {
                    JSONObject lo = ls.getJSONObject(j);
                    Line l = new Line();
                    l.who = lo.optString("who");
                    l.en = lo.optString("en");
                    l.bn = lo.optString("bn");
                    d.lines.add(l);
                }
                dialogues.add(d);
            }
        } catch (Exception ignored) { }
        loaded = true;
    }
}

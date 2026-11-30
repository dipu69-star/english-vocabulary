package io.github.dipu69_star.twa;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * English Vocabulary 2.0 — fully native (no web view, no website).
 * Five tabs: Home dashboard, Library, Favourites, Cards (SRS review + browse),
 * Quiz (multiple modes). Learning data lives in LearnDb (SQLite); settings and
 * favourites in SharedPreferences. Framework APIs only, so it stays smooth on
 * normal phones.
 */
public class MainActivity extends Activity {
    static final String APP_VERSION = "2.2";
    private static final String PREFS = "vocab";
    private static final int PAGE = 80;
    private static final int REQ_EXPORT = 41, REQ_RESTORE = 42, REQ_IMPORT = 43;

    // Theme-driven palette (assigned from Theme in onCreate).
    private Theme th;
    private int BG, SURFACE, SURFACE2, TEXT, MUTED, BODY, HINT;
    private int ACCENT, GOLD, RED, ON_ACCENT, ON_GOLD;

    private final WordData data = new WordData();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LearnDb db;
    private final Set<String> favs = new HashSet<>();
    private List<Word> customWords = new ArrayList<>();
    private List<Word> combined = new ArrayList<>(); // library + notebook, rebuilt on change
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private int speakGen = 0;

    private SeasonOverlay season;
    private FrameLayout tabHost;
    private final TextView[] navBtns = new TextView[5];
    private View[] panels = new View[5];
    private int curTab = 0;
    private TextView headerSub;

    // Home dashboard
    private LinearLayout homeBox;

    // Phase 2 content modules (grammar / idioms / phrasal verbs / speaking)
    private final TextView[] learnSubs = new TextView[4];
    private boolean contentLoading = false;
    private final List<Runnable> contentWaiters = new ArrayList<>();
    private TextView aboutView;

    // Library state
    private String selCat = "all", selLevel = "all", query = "";
    private EditText searchBox;
    private TextView clearBtn, countText, onlineBtn;
    private LinearLayout histWrap, histChips;
    private TextView mineChip;
    private WordAdapter libAdapter, favAdapter;
    private TextView favEmpty;
    private final List<TextView> catChips = new ArrayList<>();
    private final List<TextView> lvlChips = new ArrayList<>();

    // Flashcards (browse mode) state
    private List<Word> flashList = new ArrayList<>();
    private int flashIdx = 0;
    private boolean flashFlipped = false, flashShuffle = false;
    private TextView flashPos, flashKnown, flashShuffleBtn;
    private LinearLayout flashCardParent;

    // Cards tab: SRS review state
    private String cardsMode = "review";
    private List<Word> reviewQueue = new ArrayList<>();
    private int revIdx = 0;
    private boolean revFlipped = false;
    private TextView revInfo, reviewChip, browseChip;
    private LinearLayout reviewBox, browseBox;

    // Quiz state
    private String quizModeSel = "mixed", quizCatSel = "all", quizLevelSel = "all";
    private int quizCountSel = 10;
    private List<Q> qs = new ArrayList<>();
    private int qIdx = 0, qScore = 0;
    private boolean qAnswered = false, qLogged = false;
    private String qLogMode = "mixed";
    private LinearLayout quizBox;

    // Quiz auto-advance (v2.2): after answering, wait N seconds then move on.
    // Pref "quizAutoNext" = seconds (0 = Off), default 3.
    private Runnable autoNextTick;
    private Button autoNextBtn;
    private String autoNextBase = "";
    private int autoNextLeft = 0;
    private float quizFracShown = 0f; // last progress fraction, for bar animation

    private int autoNextSeconds() {
        return prefs.getInt("quizAutoNext", 3);
    }

    private void cancelAutoNext() {
        if (autoNextTick != null) {
            ui.removeCallbacks(autoNextTick);
            autoNextTick = null;
        }
        if (autoNextBtn != null) {
            autoNextBtn.setText(autoNextBase);
            autoNextBtn = null;
        }
    }

    /** Start the countdown on the (already visible) Next button. Tapping Next
     *  advances immediately because its click listener cancels the timer. */
    private void scheduleAutoNext(Button nextB, String baseText) {
        cancelAutoNext();
        int secs = autoNextSeconds();
        if (secs <= 0) return;
        autoNextBtn = nextB;
        autoNextBase = baseText;
        autoNextLeft = secs;
        nextB.setText(baseText + " (" + autoNextLeft + ")");
        autoNextTick = new Runnable() {
            @Override public void run() {
                if (autoNextBtn == null) return;
                autoNextLeft--;
                if (autoNextLeft <= 0) {
                    Button b = autoNextBtn;
                    cancelAutoNext();
                    b.performClick();
                    return;
                }
                autoNextBtn.setText(autoNextBase + " (" + autoNextLeft + ")");
                ui.postDelayed(this, 1000);
            }
        };
        ui.postDelayed(autoNextTick, 1000);
    }

    private void advanceQuiz() {
        cancelAutoNext();
        qIdx++;
        if (qIdx < qs.size()) renderQuestion(); else renderQuizResult();
    }

    /** Chunky rounded quiz progress bar: surface2 track, accent fill, smooth
     *  animated fraction. Paints/RectF are preallocated — no per-frame garbage. */
    private class QuizBar extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float frac = 0f;
        private ValueAnimator anim;

        QuizBar(Context c, int trackColor, int fillColor) {
            super(c);
            trackPaint.setColor(trackColor);
            fillPaint.setColor(fillColor);
        }

        void setTarget(float target) {
            if (anim != null) anim.cancel();
            final float from = frac;
            anim = ValueAnimator.ofFloat(from, target);
            anim.setDuration(450);
            anim.addUpdateListener(a -> {
                frac = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, r, r, trackPaint);
            float fw = Math.max(h, w * frac); // keep the rounded cap visible at low %
            if (frac <= 0f) fw = 0f;
            if (fw > 0f) {
                rect.set(0, 0, fw, h);
                canvas.drawRoundRect(rect, r, r, fillPaint);
            }
        }
    }

    private static class Q {
        Word w;
        String mode;         // enbn / bnen / syn / fill / listen / spell
        List<String> opts;   // MCQ options (null for spelling)
        String correct;      // correct option text (the word itself for spelling)
        String blanked;      // fill-in-the-blank prompt sentence
    }

    private interface OptMap { String of(Word w); }
    private interface Pick { void onPick(String value); }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** Card background; light theme gets a hairline border so white cards read on white. */
    private GradientDrawable cardBg(int color, float radiusDp) {
        GradientDrawable g = rounded(color, radiusDp);
        if (th != null && th.light) g.setStroke(Math.max(1, dp(0.7f)), 0xFFD8E0DA);
        return g;
    }

    private TextView tv(String text, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private TextView sectionTitle(String label) {
        TextView t = tv(label, 12, GOLD, true);
        t.setPadding(0, dp(14), 0, dp(7));
        return t;
    }

    private TextView makeChip(String label) {
        TextView chip = tv(label, 13, TEXT, false);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setPadding(dp(13), dp(7), dp(13), dp(7));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(0, 0, dp(7), 0);
        chip.setLayoutParams(p);
        return chip;
    }

    /** A single-select chip row; the picked value is reported through Pick. */
    private LinearLayout chipGroup(String[] labels, String[] values, String current, final Pick pick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final List<TextView> chips = new ArrayList<>();
        final String[] cur = {current};
        for (int i = 0; i < labels.length; i++) {
            final String val = values[i];
            TextView chip = makeChip(labels[i]);
            chip.setTag(val);
            chip.setOnClickListener(v -> {
                cur[0] = val;
                styleChipGroup(chips, cur[0]);
                pick.onPick(val);
            });
            chips.add(chip);
            row.addView(chip);
        }
        styleChipGroup(chips, cur[0]);
        return row;
    }

    private void styleChipGroup(List<TextView> chips, String current) {
        for (TextView chip : chips) {
            boolean on = current.equals(chip.getTag());
            chip.setBackground(rounded(on ? ACCENT : SURFACE2, 999));
            chip.setTextColor(on ? ON_ACCENT : TEXT);
            chip.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private Button pillButton(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13.5f);
        b.setTextColor(fg);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setBackground(rounded(bg, 999));
        b.setAllCaps(false);
        return b;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private Word findWord(String name) {
        for (Word w : combined) if (w.w.equals(name)) return w;
        return null;
    }

    private void rebuildCombined() {
        combined = new ArrayList<>(data.words);
        combined.addAll(customWords);
    }

    private void reloadCustoms() {
        customWords = db.customs();
        rebuildCombined();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        th = Theme.resolve(this, prefs.getString("theme", "system"));
        BG = th.bg; SURFACE = th.surface; SURFACE2 = th.surface2;
        TEXT = th.text; MUTED = th.muted; BODY = th.body; HINT = th.hint;
        ACCENT = th.accent; GOLD = th.gold; RED = th.red;
        ON_ACCENT = th.onAccent; ON_GOLD = th.onGold;
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().setBackgroundDrawable(new ColorDrawable(BG));
        if (th.light) {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        db = new LearnDb(this);
        favs.addAll(prefs.getStringSet("favs", new HashSet<>()));
        selLevel = prefs.getString("defLevel", "all");
        initTts();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // Header: title block + settings gear
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(14), dp(8), dp(6));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(tv("English Vocabulary", 21, GOLD, true));
        headerSub = tv("Loading library…", 12.5f, MUTED, false);
        titles.addView(headerSub);
        head.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView gear = tv("⚙", 23, MUTED, false);
        gear.setGravity(Gravity.CENTER);
        gear.setPadding(dp(12), dp(6), dp(12), dp(6));
        gear.setOnClickListener(v -> showSettings());
        head.addView(gear);
        col.addView(head);

        tabHost = new FrameLayout(this);
        col.addView(tabHost, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Bottom navigation — five tabs in a floating pill (v2.2 restyle):
        // surface bar with rounded corners, subtle border + shadow; each tab
        // shows a ~20sp glyph above an ~11sp label, and the selected tab gets
        // a filled accent capsule with dark text.
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable navBg = rounded(SURFACE, 24);
        navBg.setStroke(Math.max(1, dp(1)), th.light ? 0xFFD8E0DA : 0x2EFFFFFF);
        nav.setBackground(navBg);
        nav.setElevation(dp(6));
        nav.setPadding(dp(6), dp(5), dp(6), dp(5));
        String[] navIcons = {"🏠", "📚", "★", "🃏", "❓"};
        String[] navNames = {"Home", "Library", "Favourites", "Cards", "Quiz"};
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            android.text.SpannableString ss =
                new android.text.SpannableString(navIcons[i] + "\n" + navNames[i]);
            ss.setSpan(new android.text.style.AbsoluteSizeSpan(dp(20)), 0,
                navIcons[i].length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new android.text.style.AbsoluteSizeSpan(dp(11)),
                navIcons[i].length() + 1, ss.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            TextView b = new TextView(this);
            b.setText(ss);
            b.setTextColor(MUTED);
            b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            b.setGravity(Gravity.CENTER);
            b.setOnClickListener(v -> switchTab(idx));
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -1, 1f);
            np.setMargins(dp(2), 0, dp(2), 0);
            nav.addView(b, np);
            navBtns[i] = b;
        }
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(-1, dp(64));
        navLp.setMargins(dp(12), dp(2), dp(12), dp(10));
        col.addView(nav, navLp);

        season = new SeasonOverlay(this);
        if (th.light) season.setSnowColor(0xFF9FB6C4);
        root.addView(season, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        // Load the library + notebook off the UI thread, then build the panels.
        new Thread(() -> {
            try { data.load(this); } catch (Exception ignored) { }
            try { reloadCustoms(); } catch (Exception ignored) { }
            ui.post(() -> {
                headerSub.setText(String.format(Locale.US,
                    "%,d words • বাংলা অর্থসহ • works offline", combined.size()));
                panels[0] = buildHomePanel();
                panels[1] = buildLibraryPanel();
                panels[2] = buildFavsPanel();
                panels[3] = buildFlashPanel();
                panels[4] = buildQuizPanel();
                for (View p : panels) {
                    p.setVisibility(View.GONE);
                    tabHost.addView(p, new FrameLayout.LayoutParams(-1, -1));
                }
                flashList = new ArrayList<>(combined);
                int saved = migratedTab();
                switchTab(saved);
                if (flashCardParent != null) renderFlash();
                ui.postDelayed(this::checkUpdate, 1500);
            });
        }).start();
    }

    /** Old versions stored tab indices 0..3 (Library/Favs/Cards/Quiz); map them once. */
    private int migratedTab() {
        if (!prefs.getBoolean("tabV2", false)) {
            int old = prefs.getInt("tab", 0);
            int mapped = old + 1;
            if (mapped < 0 || mapped > 4) mapped = 0;
            prefs.edit().putBoolean("tabV2", true).putInt("tab", mapped).apply();
            return mapped;
        }
        int saved = prefs.getInt("tab", 0);
        return saved >= 0 && saved < 5 ? saved : 0;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (season != null) season.setRunning(true);
    }

    @Override
    protected void onPause() {
        cancelAutoNext();
        if (season != null) season.setRunning(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }

    private void switchTab(int idx) {
        curTab = idx;
        prefs.edit().putInt("tab", idx).apply();
        if (idx != 4) cancelAutoNext(); // quiz panel hidden — stop any countdown
        for (int i = 0; i < 5; i++) {
            if (panels[i] != null) panels[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            boolean sel = i == idx;
            navBtns[i].setBackground(sel ? rounded(ACCENT, 16) : null);
            navBtns[i].setTextColor(sel ? 0xFF06231A : MUTED);
        }
        if (idx == 0) refreshHome();
        else if (idx == 1) refreshLibrary();
        else if (idx == 2) refreshFavs();
        else if (idx == 3) refreshCards();
    }

    // ---------------------------------------------------------------- TTS
    private void initTts() {
        tts = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) return;
            applyTtsSettings();
            ttsReady = true;
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { restoreSpeakBtn(id); }
            @Override public void onError(String id) { restoreSpeakBtn(id); }
        });
    }

    /** Accent (US/UK) + speed (Normal 0.88 / Slow 0.65) from settings, with
     *  graceful fallback when the device has no matching voice. */
    private void applyTtsSettings() {
        if (tts == null) return;
        Locale loc = "UK".equals(prefs.getString("accent", "US")) ? Locale.UK : Locale.US;
        try {
            tts.setLanguage(loc);
            Set<Voice> voices = tts.getVoices();
            if (voices != null) {
                for (Voice v : voices) {
                    if (loc.equals(v.getLocale())) { tts.setVoice(v); break; }
                }
            }
        } catch (Exception ignored) { }
        tts.setSpeechRate("slow".equals(prefs.getString("speed", "normal")) ? 0.65f : 0.88f);
    }

    private Button speakingBtn;
    private String speakingBtnText;
    private void restoreSpeakBtn(String id) {
        ui.post(() -> {
            if (speakingBtn != null && id.equals(speakingBtn.getTag())) {
                speakingBtn.setText(speakingBtnText);
                speakingBtn = null;
            }
        });
    }

    private void speak(String text, Button btn) {
        if (!ttsReady || tts == null) {
            Toast.makeText(this, "Audio not available on this device", Toast.LENGTH_SHORT).show();
            return;
        }
        applyTtsSettings();
        String id = "u" + (++speakGen);
        if (btn != null) {
            speakingBtn = btn;
            speakingBtnText = btn.getText().toString();
            btn.setTag(id);
            btn.setText("🔊 Playing…");
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
    }

    // --------------------------------------------------------- Home dashboard
    private View buildHomePanel() {
        ScrollView sv = new ScrollView(this);
        homeBox = new LinearLayout(this);
        homeBox.setOrientation(LinearLayout.VERTICAL);
        homeBox.setPadding(dp(14), dp(6), dp(14), dp(16));
        sv.addView(homeBox);
        return sv;
    }

    private LinearLayout statCard(String label, String value, int valueColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg(SURFACE, 14));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.addView(tv(value, 21, valueColor, true));
        TextView l = tv(label, 12, MUTED, false);
        l.setPadding(0, dp(2), 0, 0);
        card.addView(l);
        return card;
    }

    /** The Word of the Day card (moved here from the old Library tab). */
    private View buildWodCard() {
        final Word wod = data.wordOfTheDay();
        if (wod == null) return null;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xFF0A4F45, 0xFF0E6B57});
        g.setCornerRadius(dp(16));
        card.setBackground(g);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        card.addView(tv("✦ WORD OF THE DAY", 11, 0xFFBFE8D8, true));
        TextView wLine = tv(wod.w + "   " + wod.ipa + " • " + wod.bp, 19, Color.WHITE, true);
        wLine.setPadding(0, dp(4), 0, 0);
        card.addView(wLine);
        TextView dLine = tv(wod.bn + " — " + wod.def, 13.5f, 0xFFE6F4EC, false);
        dLine.setPadding(0, dp(2), 0, dp(8));
        card.addView(dLine);
        Button listen = new Button(this);
        listen.setText("🔊 Listen");
        listen.setTextSize(13);
        listen.setTextColor(0xFF0A4F45);
        listen.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        listen.setBackground(rounded(Color.WHITE, 999));
        listen.setPadding(dp(14), 0, dp(14), 0);
        listen.setOnClickListener(v -> speak(wod.w, listen));
        card.addView(listen, new LinearLayout.LayoutParams(-2, dp(38)));
        card.setOnClickListener(v -> showDetail(wod));
        return card;
    }

    private void refreshHome() {
        if (homeBox == null || db == null) return;
        homeBox.removeAllViews();
        long today = LearnDb.today();
        int goal = prefs.getInt("goal", 10);

        // Stat cards: totals + learned, then due + streak
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(statCard("Total vocabulary",
            String.format(Locale.US, "%,d", combined.size()), TEXT),
            new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(0, -2, 1f);
        gap.setMargins(dp(10), 0, 0, 0);
        r1.addView(statCard("Words learned",
            String.format(Locale.US, "%,d", db.learnedCount()), ACCENT), gap);
        homeBox.addView(r1, lp(-1, -2, 0, 0, 0, 10));

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.addView(statCard("Due today", String.valueOf(db.dueCount(today)), GOLD),
            new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(0, -2, 1f);
        gap2.setMargins(dp(10), 0, 0, 0);
        r2.addView(statCard("Learning streak", db.streak() + " days 🔥", TEXT), gap2);
        homeBox.addView(r2, lp(-1, -2, 0, 0, 0, 10));

        // Daily goal progress
        int[] act = db.activityRow(today);
        int doneToday = act[0] + act[1];
        LinearLayout goalCard = new LinearLayout(this);
        goalCard.setOrientation(LinearLayout.VERTICAL);
        goalCard.setBackground(cardBg(SURFACE, 14));
        goalCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        goalCard.addView(tv("🎯 Daily goal", 12, GOLD, true));
        TextView gv = tv(doneToday + " / " + goal + " words today", 16, TEXT, true);
        gv.setPadding(0, dp(3), 0, dp(8));
        goalCard.addView(gv);
        ProgressBar gbar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        gbar.setMax(Math.max(1, goal));
        gbar.setProgress(Math.min(doneToday, goal));
        gbar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        goalCard.addView(gbar, new LinearLayout.LayoutParams(-1, dp(8)));
        homeBox.addView(goalCard, lp(-1, -2, 0, 0, 0, 10));

        // Quiz accuracy
        int[] qt = db.quizTotals();
        String accText = qt[0] > 0
            ? Math.round(100.0 * qt[1] / qt[0]) + "%  (" + qt[1] + " / " + qt[0] + ")"
            : "No quizzes yet";
        homeBox.addView(statCard("Quiz accuracy • " + db.quizCount() + " quizzes taken",
            accText, TEXT), lp(-1, -2, 0, 0, 0, 4));

        // Last 7 days activity bars
        homeBox.addView(sectionTitle("LAST 7 DAYS"));
        LinearLayout weekCard = new LinearLayout(this);
        weekCard.setOrientation(LinearLayout.VERTICAL);
        weekCard.setBackground(cardBg(SURFACE, 14));
        weekCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        int[] vals = db.last7Activity();
        int max = 1;
        for (int v : vals) max = Math.max(max, v);
        LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.HORIZONTAL);
        String[] dayLetters = {"S", "M", "T", "W", "T", "F", "S"};
        for (int i = 0; i < 7; i++) {
            long day = today - (6 - i);
            int dow = (int) ((day + 4) % 7); // epoch day 0 was a Thursday; Sunday = 0 here
            LinearLayout colV = new LinearLayout(this);
            colV.setOrientation(LinearLayout.VERTICAL);
            colV.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView val = tv(vals[i] > 0 ? String.valueOf(vals[i]) : "", 10, MUTED, false);
            val.setGravity(Gravity.CENTER);
            colV.addView(val);
            LinearLayout area = new LinearLayout(this);
            area.setOrientation(LinearLayout.VERTICAL);
            area.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            View bar = new View(this);
            int h = dp(5) + (int) (dp(34) * (vals[i] / (float) max));
            bar.setLayoutParams(new LinearLayout.LayoutParams(dp(18), h));
            bar.setBackground(rounded(i == 6 ? ACCENT : (th.light ? 0xFF9CC9B6 : 0xFF3A5A48), 4));
            area.addView(bar);
            colV.addView(area, new LinearLayout.LayoutParams(-1, dp(42)));
            TextView lab = tv(dayLetters[dow], 10, i == 6 ? ACCENT : MUTED, i == 6);
            lab.setGravity(Gravity.CENTER);
            lab.setPadding(0, dp(3), 0, 0);
            colV.addView(lab);
            bars.addView(colV, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        weekCard.addView(bars);
        homeBox.addView(weekCard, lp(-1, -2, 0, 0, 0, 4));

        // Word of the Day
        View wod = buildWodCard();
        if (wod != null) homeBox.addView(wod, lp(-1, -2, 0, 8, 0, 10));

        // Daily challenge
        Button challenge = pillButton("🎯 Daily Challenge — 5 questions", ACCENT, ON_ACCENT);
        challenge.setOnClickListener(v -> startDailyChallenge());
        homeBox.addView(challenge, new LinearLayout.LayoutParams(-1, dp(50)));

        // Recently viewed
        homeBox.addView(sectionTitle("RECENTLY VIEWED"));
        List<String> rec = db.recents();
        if (rec.isEmpty()) {
            homeBox.addView(tv("Words you open will appear here.", 13, MUTED, false));
        } else {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (final String name : rec) {
                TextView chip = makeChip(name);
                chip.setBackground(rounded(SURFACE2, 999));
                chip.setOnClickListener(v -> {
                    Word w = findWord(name);
                    if (w != null) showDetail(w);
                });
                row.addView(chip);
            }
            hs.addView(row);
            homeBox.addView(hs);
        }

        // My Notebook summary
        homeBox.addView(sectionTitle("MY NOTEBOOK"));
        LinearLayout nb = new LinearLayout(this);
        nb.setOrientation(LinearLayout.VERTICAL);
        nb.setBackground(cardBg(SURFACE, 14));
        nb.setPadding(dp(14), dp(12), dp(14), dp(12));
        nb.addView(tv("📓 Personal vocabulary", 15, TEXT, true));
        TextView nbs = tv(customWords.size() + " custom words — tap to open your notebook",
            12.5f, MUTED, false);
        nbs.setPadding(0, dp(2), 0, 0);
        nb.addView(nbs);
        nb.setOnClickListener(v -> {
            selCat = "mine";
            switchTab(1);
            styleChips();
            refreshLibrary();
        });
        homeBox.addView(nb);

        // Learn more — Phase 2 content modules
        homeBox.addView(sectionTitle("LEARN MORE"));
        final String[][] mods = {
            {"📘", "Grammar", "11 topics, explained in Bangla"},
            {"💬", "Idioms", "Common idioms with meanings"},
            {"🔗", "Phrasal Verbs", "Everyday phrasal verbs"},
            {"🗣️", "Speaking Practice", "Daily conversations with audio"},
        };
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2; c++) {
                final int idx = r * 2 + c;
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(cardBg(SURFACE, 14));
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                card.addView(tv(mods[idx][0] + "  " + mods[idx][1], 15.5f, TEXT, true));
                TextView sub = tv(mods[idx][2], 12, MUTED, false);
                sub.setPadding(0, dp(3), 0, 0);
                card.addView(sub);
                learnSubs[idx] = sub;
                card.setOnClickListener(v -> openModule(idx));
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (c == 1) cp.setMargins(dp(10), 0, 0, 0);
                row.addView(card, cp);
            }
            homeBox.addView(row, lp(-1, -2, 0, 0, 0, r == 0 ? 10 : 0));
        }
        if (Content.loaded) updateLearnCounts();
    }

    /** 5-question mixed quiz from due words first, then new words; random fill if short. */
    private void startDailyChallenge() {
        List<Word> pool = new ArrayList<>();
        long today = LearnDb.today();
        for (String name : db.dueWordNames(today)) {
            Word w = findWord(name);
            if (w != null && !pool.contains(w)) pool.add(w);
        }
        for (Word w : combined) {
            if (pool.size() >= 5) break;
            if (!db.hasProgress(w.w) && !pool.contains(w)) pool.add(w);
        }
        if (pool.size() < 5) {
            List<Word> all = new ArrayList<>(combined);
            Collections.shuffle(all, new Random());
            for (Word w : all) {
                if (pool.size() >= 5) break;
                if (!pool.contains(w)) pool.add(w);
            }
        }
        if (pool.isEmpty()) { toast("No words available yet"); return; }
        switchTab(4);
        startQuiz(pool, "mixed");
    }

    // --------------------------------------- Phase 2: content modules
    /** Parse the bundled content JSON once, off the UI thread; queue callers. */
    private void ensureContent(final Runnable onReady) {
        if (Content.loaded) { onReady.run(); return; }
        contentWaiters.add(onReady);
        if (contentLoading) return;
        contentLoading = true;
        new Thread(() -> {
            Content.load(this);
            ui.post(() -> {
                contentLoading = false;
                List<Runnable> rs = new ArrayList<>(contentWaiters);
                contentWaiters.clear();
                for (Runnable r : rs) r.run();
            });
        }).start();
    }

    private void updateLearnCounts() {
        if (!Content.loaded) return;
        String[] subs = {
            Content.grammar.size() + " topics, explained in Bangla",
            Content.idioms.size() + " idioms with examples",
            Content.phrasals.size() + " phrasal verbs with examples",
            Content.dialogues.size() + " everyday dialogues",
        };
        for (int i = 0; i < 4; i++) {
            if (learnSubs[i] != null) learnSubs[i].setText(subs[i]);
        }
    }

    private void openModule(final int idx) {
        if (!Content.loaded) toast("Loading content…");
        ensureContent(() -> {
            updateLearnCounts();
            switch (idx) {
                case 0: showGrammarList(); break;
                case 1: showIdiomPanel(); break;
                case 2: showPhrasalPanel(); break;
                default: showSpeakingPanel(); break;
            }
        });
    }

    /** Speak several lines in sequence (QUEUE_ADD); the button shows
     *  "Playing…" and restores when the last line finishes. */
    private void speakAll(List<String> lines, Button btn) {
        if (!ttsReady || tts == null) {
            toast("Audio not available on this device");
            return;
        }
        if (lines.isEmpty()) return;
        applyTtsSettings();
        if (btn != null) {
            speakingBtn = btn;
            speakingBtnText = btn.getText().toString();
            btn.setTag("u" + (speakGen + lines.size()));
            btn.setText("🔊 Playing…");
        }
        for (int i = 0; i < lines.size(); i++) {
            String id = "u" + (++speakGen);
            tts.speak(lines.get(i),
                i == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, id);
        }
    }

    private Button speakBtn(final String text) {
        Button b = pillButton("🔊", SURFACE2, TEXT);
        b.setOnClickListener(v -> speak(text, b));
        return b;
    }

    private EditText searchField(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(HINT);
        e.setTextColor(TEXT);
        e.setTextSize(15);
        e.setSingleLine(true);
        e.setBackground(rounded(SURFACE2, 12));
        e.setPadding(dp(14), 0, dp(14), 0);
        return e;
    }

    private interface TextIn { void onText(String s); }

    private TextWatcher watcher(final TextIn in) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { in.onText(e.toString().trim()); }
        };
    }

    /** Two-line list adapter (main + sub) for the content panels. */
    private class TwoLineAdapter extends BaseAdapter {
        private List<String[]> rows = new ArrayList<>();
        void setRows(List<String[]> r) { rows = r; notifyDataSetChanged(); }
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int pos) { return rows.get(pos); }
        @Override public long getItemId(int pos) { return pos; }
        @Override public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout row;
            TextView main, sub;
            if (convert == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(16), dp(11), dp(16), dp(11));
                main = tv("", 16, TEXT, true);
                sub = tv("", 13, MUTED, false);
                sub.setPadding(0, dp(2), 0, 0);
                row.addView(main);
                row.addView(sub);
                row.setTag(new TextView[]{main, sub});
            } else {
                row = (LinearLayout) convert;
                TextView[] h = (TextView[]) row.getTag();
                main = h[0]; sub = h[1];
            }
            main.setText(rows.get(pos)[0]);
            sub.setText(rows.get(pos)[1]);
            return row;
        }
    }

    /** Full-screen panel in the Settings style; the Android back button
     *  dismisses it and returns to what is underneath. Returns the vertical
     *  body under the header for the caller to fill. */
    private LinearLayout panelBody(String title, Dialog[] out) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(BG);
        box.setPadding(dp(18), dp(14), dp(18), dp(16));
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        headRow.addView(tv(title, 19, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = tv("✕", 18, MUTED, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(10), dp(6), dp(10), dp(6));
        close.setOnClickListener(v -> d.dismiss());
        headRow.addView(close);
        box.addView(headRow);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        box.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        d.setContentView(box);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(new ColorDrawable(BG));
            d.getWindow().setLayout(-1, -1);
        }
        out[0] = d;
        d.show();
        return body;
    }

    /** Scrollable detail column inside a full-screen panel. */
    private LinearLayout detailColumn(String title, Dialog[] out) {
        LinearLayout body = panelBody(title, out);
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(2), dp(2), dp(2), dp(10));
        sv.addView(col);
        body.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return col;
    }

    /** One example row: English text + Bangla under it + a speak button. */
    private LinearLayout exampleRow(final String en, String bn) {
        LinearLayout er = new LinearLayout(this);
        er.setOrientation(LinearLayout.HORIZONTAL);
        er.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(tv(en, 14.5f, TEXT, false));
        if (bn != null && !bn.isEmpty()) {
            TextView b = tv(bn, 13, MUTED, false);
            b.setPadding(0, dp(1), 0, 0);
            texts.addView(b);
        }
        er.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        er.addView(speakBtn(en), new LinearLayout.LayoutParams(dp(48), dp(40)));
        er.setPadding(0, dp(5), 0, dp(5));
        return er;
    }

    // ---- Grammar
    private void showGrammarList() {
        Dialog[] holder = new Dialog[1];
        LinearLayout body = panelBody("📘 Grammar", holder);
        final TwoLineAdapter ad = new TwoLineAdapter();
        List<String[]> rows = new ArrayList<>();
        for (Content.GrammarTopic t : Content.grammar) {
            rows.add(new String[]{t.titleEn, t.titleBn});
        }
        ad.setRows(rows);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(android.graphics.Color.TRANSPARENT);
        list.setAdapter(ad);
        list.setOnItemClickListener((p, v, pos, id) -> showGrammarTopic(Content.grammar.get(pos)));
        body.addView(list, new LinearLayout.LayoutParams(-1, -1));
    }

    private void showGrammarTopic(final Content.GrammarTopic t) {
        Dialog[] holder = new Dialog[1];
        LinearLayout col = detailColumn(t.titleEn, holder);
        col.addView(tv(t.titleBn, 15, ACCENT, true));
        TextView intro = tv(t.introBn, 14.5f, BODY, false);
        intro.setLineSpacing(0, 1.3f);
        intro.setPadding(0, dp(8), 0, 0);
        col.addView(intro);
        col.addView(sectionTitle("নিয়ম — RULES"));
        for (String r : t.rules) {
            TextView rv = tv("•  " + r, 14, BODY, false);
            rv.setLineSpacing(0, 1.25f);
            rv.setPadding(0, dp(3), 0, dp(3));
            col.addView(rv);
        }
        col.addView(sectionTitle("উদাহরণ — EXAMPLES"));
        for (String[] e : t.examples) col.addView(exampleRow(e[0], e[1]));
    }

    // ---- Idioms
    private void showIdiomPanel() {
        Dialog[] holder = new Dialog[1];
        LinearLayout body = panelBody("💬 Idioms", holder);
        EditText search = searchField("Search idioms or বাংলা অর্থ…");
        body.addView(search, lp(-1, dp(46), 0, 2, 0, 8));
        final List<Content.Idiom> view = new ArrayList<>(Content.idioms);
        final TwoLineAdapter ad = new TwoLineAdapter();
        final Runnable fill = () -> {
            List<String[]> rows = new ArrayList<>();
            for (Content.Idiom d : view) rows.add(new String[]{d.idiom, d.meaningBn});
            ad.setRows(rows);
        };
        fill.run();
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(android.graphics.Color.TRANSPARENT);
        list.setAdapter(ad);
        list.setOnItemClickListener((p, v, pos, id) -> showIdiomDetail(view.get(pos)));
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        search.addTextChangedListener(watcher(q -> {
            view.clear();
            String s = q.toLowerCase();
            for (Content.Idiom d : Content.idioms) {
                if (d.idiom.toLowerCase().contains(s) || d.meaningBn.contains(q)) view.add(d);
            }
            fill.run();
        }));
    }

    private void showIdiomDetail(final Content.Idiom d) {
        Dialog[] holder = new Dialog[1];
        LinearLayout col = detailColumn(d.idiom, holder);
        col.addView(sectionTitle("অর্থ — MEANING"));
        col.addView(tv(d.meaningBn, 17, ACCENT, true));
        col.addView(sectionTitle("কখন ব্যবহার হয় — WHEN TO USE"));
        TextView ex = tv(d.explanationBn, 14.5f, BODY, false);
        ex.setLineSpacing(0, 1.3f);
        col.addView(ex);
        col.addView(sectionTitle("উদাহরণ — EXAMPLE"));
        col.addView(exampleRow(d.example, d.exampleBn));
    }

    // ---- Phrasal verbs
    private void showPhrasalPanel() {
        Dialog[] holder = new Dialog[1];
        LinearLayout body = panelBody("🔗 Phrasal Verbs", holder);
        EditText search = searchField("Search phrasal verbs or বাংলা অর্থ…");
        body.addView(search, lp(-1, dp(46), 0, 2, 0, 8));
        final List<Content.Phrasal> view = new ArrayList<>(Content.phrasals);
        final TwoLineAdapter ad = new TwoLineAdapter();
        final Runnable fill = () -> {
            List<String[]> rows = new ArrayList<>();
            for (Content.Phrasal p : view) rows.add(new String[]{p.verb, p.meaningBn});
            ad.setRows(rows);
        };
        fill.run();
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(android.graphics.Color.TRANSPARENT);
        list.setAdapter(ad);
        list.setOnItemClickListener((p, v, pos, id) -> showPhrasalDetail(view.get(pos)));
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        search.addTextChangedListener(watcher(q -> {
            view.clear();
            String s = q.toLowerCase();
            for (Content.Phrasal p : Content.phrasals) {
                if (p.verb.toLowerCase().contains(s) || p.meaningBn.contains(q)) view.add(p);
            }
            fill.run();
        }));
    }

    private void showPhrasalDetail(final Content.Phrasal d) {
        Dialog[] holder = new Dialog[1];
        LinearLayout col = detailColumn(d.verb, holder);
        col.addView(sectionTitle("অর্থ — MEANING"));
        for (String sense : d.meaningBn.split("; ")) {
            TextView sv = tv("•  " + sense.trim(), 15.5f, ACCENT, true);
            sv.setPadding(0, dp(2), 0, dp(2));
            col.addView(sv);
        }
        col.addView(sectionTitle("উদাহরণ — EXAMPLE"));
        col.addView(exampleRow(d.example, d.exampleBn));
    }

    // ---- Speaking practice
    private void showSpeakingPanel() {
        Dialog[] holder = new Dialog[1];
        LinearLayout body = panelBody("🗣️ Speaking Practice", holder);
        final TwoLineAdapter ad = new TwoLineAdapter();
        List<String[]> rows = new ArrayList<>();
        for (Content.Dialogue d : Content.dialogues) {
            rows.add(new String[]{d.titleEn, d.titleBn + "  •  " + d.lines.size() + " lines"});
        }
        ad.setRows(rows);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(android.graphics.Color.TRANSPARENT);
        list.setAdapter(ad);
        list.setOnItemClickListener((p, v, pos, id) -> showDialogue(Content.dialogues.get(pos)));
        body.addView(list, new LinearLayout.LayoutParams(-1, -1));
    }

    private void showDialogue(final Content.Dialogue d) {
        Dialog[] holder = new Dialog[1];
        LinearLayout body = panelBody(d.titleEn, holder);
        TextView sub = tv(d.titleBn, 13.5f, MUTED, false);
        body.addView(sub, lp(-1, -2, 0, 0, 0, 6));
        final Button playAll = pillButton("▶  Play all", ACCENT, ON_ACCENT);
        playAll.setOnClickListener(v -> {
            List<String> lines = new ArrayList<>();
            for (Content.Line l : d.lines) lines.add(l.en);
            speakAll(lines, playAll);
        });
        body.addView(playAll, lp(-1, dp(46), 0, 0, 0, 6));
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (final Content.Line l : d.lines) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(tv(l.who, 11.5f, GOLD, true));
            TextView en = tv(l.en, 15, TEXT, false);
            en.setPadding(0, dp(1), 0, 0);
            texts.addView(en);
            TextView bn = tv(l.bn, 13, MUTED, false);
            bn.setPadding(0, dp(1), 0, 0);
            texts.addView(bn);
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(speakBtn(l.en), new LinearLayout.LayoutParams(dp(48), dp(40)));
            row.setPadding(0, dp(7), 0, dp(7));
            col.addView(row);
        }
        sv.addView(col);
        body.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    // ------------------------------------------------------------- Library
    private View buildLibraryPanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(4), dp(12), 0);

        // Search row
        LinearLayout srow = new LinearLayout(this);
        srow.setOrientation(LinearLayout.HORIZONTAL);
        srow.setGravity(Gravity.CENTER_VERTICAL);
        searchBox = new EditText(this);
        searchBox.setHint("Search words or বাংলা অর্থ…");
        searchBox.setHintTextColor(HINT);
        searchBox.setTextColor(TEXT);
        searchBox.setTextSize(15);
        searchBox.setSingleLine(true);
        searchBox.setBackground(rounded(SURFACE2, 12));
        searchBox.setPadding(dp(14), 0, dp(14), 0);
        srow.addView(searchBox, new LinearLayout.LayoutParams(0, dp(46), 1f));
        clearBtn = tv("✕", 16, MUTED, true);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(v -> searchBox.setText(""));
        srow.addView(clearBtn, new LinearLayout.LayoutParams(dp(38), dp(46)));
        col.addView(srow, lp(-1, -2, 0, 0, 0, 6));

        // Recent-search chips (visible while the search box is empty)
        histWrap = new LinearLayout(this);
        histWrap.setOrientation(LinearLayout.VERTICAL);
        TextView histLabel = tv("🕘 Recent searches", 11, MUTED, true);
        histLabel.setPadding(0, 0, 0, dp(5));
        histWrap.addView(histLabel);
        HorizontalScrollView hhs = new HorizontalScrollView(this);
        hhs.setHorizontalScrollBarEnabled(false);
        histChips = new LinearLayout(this);
        histChips.setOrientation(LinearLayout.HORIZONTAL);
        hhs.addView(histChips);
        histWrap.addView(hhs);
        histWrap.setVisibility(View.GONE);
        col.addView(histWrap, lp(-1, -2, 0, 0, 0, 6));

        // Category chips (+ the notebook chip at the end, shown when customs exist)
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        for (WordData.Cat c : WordData.CATS) {
            TextView chip = makeChip(c.bn);
            chip.setTag(c.id);
            chip.setOnClickListener(v -> {
                selCat = c.id;
                styleChips();
                refreshLibrary();
            });
            catChips.add(chip);
            chipRow.addView(chip);
        }
        mineChip = makeChip("📓 My words");
        mineChip.setTag("mine");
        mineChip.setVisibility(View.GONE);
        mineChip.setOnClickListener(v -> {
            selCat = "mine";
            styleChips();
            refreshLibrary();
        });
        chipRow.addView(mineChip);
        hs.addView(chipRow);
        col.addView(hs, lp(-1, -2, 0, 0, 0, 6));

        // Level chips
        LinearLayout lvlRow = new LinearLayout(this);
        lvlRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] lvlLabels = {"All levels", "Beginner", "Intermediate", "Advanced"};
        for (int i = 0; i < WordData.LEVELS.length; i++) {
            final String lv = WordData.LEVELS[i];
            TextView chip = makeChip(lvlLabels[i]);
            chip.setOnClickListener(v -> {
                selLevel = lv;
                styleChips();
                refreshLibrary();
            });
            lvlChips.add(chip);
            lvlRow.addView(chip);
        }
        col.addView(lvlRow, lp(-1, -2, 0, 0, 0, 4));

        // Count + add-word row
        LinearLayout crow = new LinearLayout(this);
        crow.setOrientation(LinearLayout.HORIZONTAL);
        crow.setGravity(Gravity.CENTER_VERTICAL);
        countText = tv("", 12, MUTED, false);
        crow.addView(countText, new LinearLayout.LayoutParams(0, -2, 1f));
        Button addBtn = pillButton("+ Add word", ACCENT, ON_ACCENT);
        addBtn.setTextSize(12.5f);
        addBtn.setPadding(dp(14), 0, dp(14), 0);
        addBtn.setOnClickListener(v -> showWordEditor(null));
        crow.addView(addBtn, new LinearLayout.LayoutParams(-2, dp(36)));
        col.addView(crow, lp(-1, -2, 2, 0, 0, 2));

        onlineBtn = tv("", 13.5f, ACCENT, true);
        onlineBtn.setGravity(Gravity.CENTER);
        onlineBtn.setBackground(rounded(SURFACE2, 12));
        onlineBtn.setPadding(0, dp(11), 0, dp(11));
        onlineBtn.setVisibility(View.GONE);
        onlineBtn.setOnClickListener(v -> onlineLookup(query.trim()));
        col.addView(onlineBtn, lp(-1, -2, 0, 2, 0, 6));

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(Color.TRANSPARENT);
        libAdapter = new WordAdapter(true);
        list.setAdapter(libAdapter);
        list.setOnItemClickListener((p, v, pos, id) -> showDetail(libAdapter.wordAt(pos)));
        list.setOnScrollListener(growOnScroll(libAdapter));
        col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) {
                clearBtn.setVisibility(e.length() > 0 ? View.VISIBLE : View.GONE);
                ui.removeCallbacks(refreshRun);
                ui.postDelayed(refreshRun, 180);
            }
        });
        styleChips();
        refreshLibrary();
        return col;
    }

    private final Runnable refreshRun = () -> {
        query = searchBox.getText().toString();
        refreshLibrary();
    };

    private void styleChips() {
        for (TextView chip : catChips) {
            boolean on = selCat.equals(chip.getTag());
            chip.setBackground(rounded(on ? ACCENT : SURFACE2, 999));
            chip.setTextColor(on ? ON_ACCENT : TEXT);
            chip.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
        if (mineChip != null) {
            boolean on = "mine".equals(selCat);
            mineChip.setBackground(rounded(on ? GOLD : SURFACE2, 999));
            mineChip.setTextColor(on ? ON_GOLD : TEXT);
            mineChip.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
        for (int i = 0; i < lvlChips.size(); i++) {
            boolean on = selLevel.equals(WordData.LEVELS[i]);
            TextView chip = lvlChips.get(i);
            chip.setBackground(rounded(on ? GOLD : SURFACE2, 999));
            chip.setTextColor(on ? ON_GOLD : TEXT);
            chip.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void refreshLibrary() {
        if (libAdapter == null) return;
        String q = query.trim();
        List<Word> res;
        if ("mine".equals(selCat)) {
            res = data.filtered(customWords, "all", selLevel, false, favs, q);
        } else {
            res = data.filtered(combined, selCat, selLevel, false, favs, q);
        }
        libAdapter.setSource(res);
        if ("mine".equals(selCat)) {
            countText.setText(res.size() + " my words");
        } else {
            countText.setText(res.size() == combined.size()
                ? String.format(Locale.US, "%,d words", res.size())
                : String.format(Locale.US, "%,d of %,d words", res.size(), combined.size()));
        }
        boolean offerOnline = !q.isEmpty() && res.isEmpty() && !"mine".equals(selCat);
        onlineBtn.setVisibility(offerOnline ? View.VISIBLE : View.GONE);
        if (offerOnline) onlineBtn.setText("🌐  Search online for “" + q + "”");
        if (mineChip != null) {
            mineChip.setVisibility(customWords.isEmpty() ? View.GONE : View.VISIBLE);
        }
        refreshHistory();
    }

    private void refreshHistory() {
        if (histWrap == null || db == null) return;
        List<String> hist = query.trim().isEmpty() ? db.searches() : new ArrayList<>();
        histWrap.setVisibility(hist.isEmpty() ? View.GONE : View.VISIBLE);
        histChips.removeAllViews();
        for (final String hq : hist) {
            TextView chip = makeChip(hq);
            chip.setBackground(rounded(SURFACE2, 999));
            chip.setOnClickListener(v -> searchBox.setText(hq));
            histChips.addView(chip);
        }
        if (!hist.isEmpty()) {
            TextView clear = makeChip("✕ Clear");
            clear.setTextColor(RED);
            clear.setBackground(rounded(SURFACE2, 999));
            clear.setOnClickListener(v -> {
                db.clearSearches();
                refreshHistory();
                toast("Search history cleared");
            });
            histChips.addView(clear);
        }
    }

    private AbsListView.OnScrollListener growOnScroll(final WordAdapter ad) {
        return new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int s) { }
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                if (total > 0 && first + visible >= total - 12) ad.grow();
            }
        };
    }

    // ------------------------------------------------------------ Favourites
    private View buildFavsPanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), dp(8), dp(12), 0);
        favEmpty = tv("No favourites yet.\nTap ★ on any word to save it here.", 15, MUTED, false);
        favEmpty.setGravity(Gravity.CENTER);
        favEmpty.setVisibility(View.GONE);
        col.addView(favEmpty, lp(-1, -2, 0, 40, 0, 0));
        ListView list = new ListView(this);
        list.setDivider(null);
        favAdapter = new WordAdapter(false);
        list.setAdapter(favAdapter);
        list.setOnItemClickListener((p, v, pos, id) -> showDetail(favAdapter.wordAt(pos)));
        list.setOnScrollListener(growOnScroll(favAdapter));
        col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        return col;
    }

    private void refreshFavs() {
        if (favAdapter == null) return;
        List<Word> res = data.filtered(combined, "all", "all", true, favs, "");
        favAdapter.setSource(res);
        favEmpty.setVisibility(res.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void toggleFav(Word w) {
        if (favs.contains(w.w)) favs.remove(w.w); else favs.add(w.w);
        prefs.edit().putStringSet("favs", new HashSet<>(favs)).apply();
        if (libAdapter != null) libAdapter.notifyDataSetChanged();
        if (curTab == 2) refreshFavs();
        else if (favAdapter != null) favAdapter.notifyDataSetChanged();
    }

    // --------------------------------------------------------------- Adapter
    private class WordAdapter extends BaseAdapter {
        private final boolean markTop;
        private List<Word> src = new ArrayList<>();
        private int limit = PAGE;

        WordAdapter(boolean markTop) { this.markTop = markTop; }

        void setSource(List<Word> list) {
            src = list;
            limit = PAGE;
            notifyDataSetChanged();
        }
        void grow() {
            if (limit < src.size()) {
                limit += PAGE;
                notifyDataSetChanged();
            }
        }
        Word wordAt(int pos) { return src.get(pos); }
        @Override public int getCount() { return Math.min(limit, src.size()); }
        @Override public Object getItem(int pos) { return src.get(pos); }
        @Override public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            Holder h;
            if (convert == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(cardBg(SURFACE, 14));
                row.setPadding(dp(14), dp(10), dp(8), dp(10));
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                h = new Holder();
                h.title = tv("", 16.5f, TEXT, true);
                h.sub = tv("", 12.5f, MUTED, false);
                h.bn = tv("", 14, BODY, false);
                texts.addView(h.title);
                texts.addView(h.sub);
                texts.addView(h.bn);
                row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
                h.star = tv("", 21, GOLD, false);
                h.star.setGravity(Gravity.CENTER);
                h.star.setPadding(dp(10), dp(8), dp(10), dp(8));
                row.addView(h.star);
                convert = row;
                convert.setTag(h);
                AbsListView.LayoutParams alp = new AbsListView.LayoutParams(-1, -2);
                row.setLayoutParams(alp);
            } else {
                h = (Holder) convert.getTag();
            }
            final Word w = src.get(pos);
            h.title.setText(w.w + (markTop && pos == 0 && !query.trim().isEmpty()
                ? "  ★ Top result" : ""));
            if (w.customId >= 0) {
                String s = "✎ My word";
                if (!w.folder.isEmpty()) s += " • 📁 " + w.folder;
                s += " • " + WordData.levelBand(w.lvl);
                h.sub.setText(s);
            } else {
                h.sub.setText(w.ipa + " • " + w.bp + " • " + WordData.levelBand(w.lvl));
            }
            h.bn.setText(w.bn);
            boolean fav = favs.contains(w.w);
            h.star.setText(fav ? "★" : "☆");
            h.star.setOnClickListener(v -> toggleFav(w));
            return convert;
        }
    }

    private static class Holder {
        TextView title, sub, bn, star;
    }

    // ---------------------------------------------------------- Word detail
    private void showDetail(final Word w) {
        db.addRecent(w.w);
        String q = query == null ? "" : query.trim();
        if (!q.isEmpty()) db.addSearch(q);

        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(cardBg(SURFACE, 18));
        box.setPadding(dp(20), dp(18), dp(20), dp(16));

        box.addView(tv(w.w, 25, TEXT, true));
        TextView sub = tv(w.ipa + "  •  " + w.bp, 14, MUTED, false);
        sub.setPadding(0, dp(2), 0, dp(8));
        box.addView(sub);
        TextView bn = tv(w.bn, 18, ACCENT, true);
        bn.setPadding(0, 0, 0, dp(6));
        box.addView(bn);
        box.addView(tv(w.def, 14.5f, BODY, false));
        String metaText = w.pos + "  •  " + WordData.catEn(w.cat)
            + "  •  " + WordData.levelBand(w.lvl);
        if (w.customId >= 0 && !w.folder.isEmpty()) metaText += "  •  📁 " + w.folder;
        TextView meta = tv(metaText, 12, MUTED, false);
        meta.setPadding(0, dp(8), 0, dp(10));
        box.addView(meta);
        if (!w.ex.isEmpty()) {
            box.addView(tv("Example", 11, GOLD, true));
            TextView ex = tv("“" + w.ex + "”\n" + w.exBn, 14, BODY, false);
            ex.setPadding(0, dp(2), 0, dp(10));
            box.addView(ex);
        }
        if (!w.syn.isEmpty()) {
            box.addView(tv("Synonyms", 11, GOLD, true));
            TextView syn = tv(w.syn, 14, BODY, false);
            syn.setPadding(0, dp(2), 0, dp(4));
            box.addView(syn);
        }
        if (!w.ant.isEmpty()) {
            box.addView(tv("Antonyms", 11, GOLD, true));
            TextView ant = tv(w.ant, 14, BODY, false);
            ant.setPadding(0, dp(2), 0, dp(4));
            box.addView(ant);
        }

        // Related words: others from the same category
        List<Word> rel = new ArrayList<>();
        for (Word x : combined) {
            if (rel.size() >= 6) break;
            if (x != w && !x.w.equals(w.w) && x.cat.equals(w.cat)) rel.add(x);
        }
        if (!rel.isEmpty()) {
            TextView relLabel = tv("Related words", 11, GOLD, true);
            relLabel.setPadding(0, dp(10), 0, dp(6));
            box.addView(relLabel);
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout rrow = new LinearLayout(this);
            rrow.setOrientation(LinearLayout.HORIZONTAL);
            for (final Word rw : rel) {
                TextView chip = makeChip(rw.w);
                chip.setBackground(rounded(SURFACE2, 999));
                chip.setOnClickListener(v -> {
                    d.dismiss();
                    showDetail(rw);
                });
                rrow.addView(chip);
            }
            hs.addView(rrow);
            box.addView(hs);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);
        Button listen = pillButton("🔊 Listen", ACCENT, ON_ACCENT);
        listen.setOnClickListener(v -> speak(w.w, listen));
        row.addView(listen, new LinearLayout.LayoutParams(0, dp(44), 1f));
        final Button favB = pillButton(favs.contains(w.w) ? "★ Saved" : "☆ Save", SURFACE2, GOLD);
        favB.setOnClickListener(v -> {
            toggleFav(w);
            favB.setText(favs.contains(w.w) ? "★ Saved" : "☆ Save");
        });
        LinearLayout.LayoutParams f2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        f2.setMargins(dp(8), 0, 0, 0);
        row.addView(favB, f2);
        Button close = pillButton("Close", SURFACE2, TEXT);
        close.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams f3 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        f3.setMargins(dp(8), 0, 0, 0);
        row.addView(close, f3);
        box.addView(row);

        if (w.customId >= 0) {
            LinearLayout row2 = new LinearLayout(this);
            row2.setOrientation(LinearLayout.HORIZONTAL);
            row2.setPadding(0, dp(8), 0, 0);
            Button edit = pillButton("✎ Edit my word", SURFACE2, TEXT);
            edit.setOnClickListener(v -> {
                d.dismiss();
                showWordEditor(w);
            });
            row2.addView(edit, new LinearLayout.LayoutParams(0, dp(44), 1f));
            Button del = pillButton("🗑 Delete", SURFACE2, RED);
            del.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Delete this word?")
                .setMessage("“" + w.w + "” will be removed from your notebook.")
                .setPositiveButton("Delete", (dlg, which) -> {
                    db.deleteCustom(w.customId);
                    reloadCustoms();
                    refreshLibrary();
                    if (curTab == 2) refreshFavs();
                    d.dismiss();
                    toast("Word deleted");
                })
                .setNegativeButton("Cancel", null)
                .show());
            LinearLayout.LayoutParams d2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
            d2.setMargins(dp(8), 0, 0, 0);
            row2.addView(del, d2);
            box.addView(row2);
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        d.setContentView(sv);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            d.getWindow().setLayout(
                (int) (getResources().getDisplayMetrics().widthPixels * 0.92), -2);
        }
        d.show();
    }

    // --------------------------------------------------------- Notebook editor
    private EditText formField(String hint, String value, boolean multiline) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(HINT);
        e.setTextColor(TEXT);
        e.setTextSize(14.5f);
        e.setText(value == null ? "" : value);
        e.setBackground(rounded(SURFACE2, 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (multiline) {
            e.setSingleLine(false);
            e.setMinLines(2);
            e.setGravity(Gravity.TOP | Gravity.LEFT);
        } else {
            e.setSingleLine(true);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, 0, 0, dp(9));
        e.setLayoutParams(p);
        return e;
    }

    private TextView formLabel(String label) {
        TextView t = tv(label, 11.5f, GOLD, true);
        t.setPadding(0, dp(2), 0, dp(5));
        return t;
    }

    /** Editor for a notebook word; existing == null creates a new one. */
    private void showWordEditor(final Word existing) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(cardBg(SURFACE, 18));
        box.setPadding(dp(18), dp(16), dp(18), dp(14));
        box.addView(tv(existing == null ? "📓 Add a word" : "✎ Edit word", 18, TEXT, true));

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, dp(10), 0, 0);
        final EditText fWord = formField("English word *", existing == null ? "" : existing.w, false);
        final EditText fBn = formField("Bangla meaning *", existing == null ? "" : existing.bn, false);
        final EditText fBp = formField("Bangla pronunciation (e.g. হ্যালো)", existing == null ? "" : existing.bp, false);
        final EditText fIpa = formField("IPA (e.g. həˈləʊ)", existing == null ? "" : existing.ipa, false);
        final EditText fPos = formField("Part of speech (noun / verb / …)", existing == null ? "" : existing.pos, false);
        final EditText fDef = formField("Simple English definition", existing == null ? "" : existing.def, true);
        final EditText fEx = formField("Example sentence", existing == null ? "" : existing.ex, true);
        final EditText fExBn = formField("Example in Bangla", existing == null ? "" : existing.exBn, false);
        final EditText fSyn = formField("Synonyms (comma separated)", existing == null ? "" : existing.syn, false);
        final EditText fFolder = formField("Folder (e.g. Exam, Travel)", existing == null ? "" : existing.folder, false);
        form.addView(formLabel("WORD *"));
        form.addView(fWord);
        form.addView(formLabel("BANGLA MEANING *"));
        form.addView(fBn);
        form.addView(formLabel("PRONUNCIATION"));
        form.addView(fBp);
        form.addView(fIpa);
        form.addView(formLabel("DETAILS"));
        form.addView(fPos);
        form.addView(fDef);
        form.addView(fEx);
        form.addView(fExBn);
        form.addView(fSyn);
        form.addView(formLabel("FOLDER"));
        form.addView(fFolder);

        // Category + level pickers (chip groups keep the dialog theme-consistent)
        final String[] catSel = {existing == null ? "daily" : existing.cat};
        final String[] lvlSel = {existing == null ? "Beginner" : existing.lvl};
        form.addView(formLabel("CATEGORY"));
        List<String> catLabels = new ArrayList<>(), catValues = new ArrayList<>();
        for (WordData.Cat c : WordData.CATS) {
            if ("all".equals(c.id)) continue;
            catLabels.add(c.en);
            catValues.add(c.id);
        }
        HorizontalScrollView catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        catScroll.addView(chipGroup(catLabels.toArray(new String[0]),
            catValues.toArray(new String[0]), catSel[0], v -> catSel[0] = v));
        form.addView(catScroll);
        form.addView(formLabel("LEVEL"));
        form.addView(chipGroup(
            new String[]{"Beginner", "Intermediate", "Advanced"},
            new String[]{"Beginner", "Intermediate", "Advanced"},
            lvlSel[0], v -> lvlSel[0] = v));

        ScrollView sv = new ScrollView(this);
        sv.addView(form);
        box.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);
        Button save = pillButton(existing == null ? "Add word" : "Save changes", ACCENT, ON_ACCENT);
        save.setOnClickListener(v -> {
            String name = fWord.getText().toString().trim();
            String meaning = fBn.getText().toString().trim();
            if (name.isEmpty() || meaning.isEmpty()) {
                toast("Word and Bangla meaning are required");
                return;
            }
            for (Word x : data.words) {
                if (x.w.equalsIgnoreCase(name)) {
                    toast("“" + name + "” is already in the library");
                    return;
                }
            }
            for (Word x : customWords) {
                if ((existing == null || x.customId != existing.customId)
                    && x.w.equalsIgnoreCase(name)) {
                    toast("“" + name + "” is already in your notebook");
                    return;
                }
            }
            String[] f = {
                name,
                fIpa.getText().toString().trim(),
                fBp.getText().toString().trim(),
                meaning,
                fPos.getText().toString().trim(),
                catSel[0],
                lvlSel[0],
                fDef.getText().toString().trim(),
                fEx.getText().toString().trim(),
                fExBn.getText().toString().trim(),
                fSyn.getText().toString().trim(),
            };
            String folder = fFolder.getText().toString().trim();
            if (existing == null) db.addCustom(f, folder);
            else db.updateCustom(existing.customId, f, folder);
            reloadCustoms();
            refreshLibrary();
            if (curTab == 2) refreshFavs();
            toast(existing == null ? "Added to your notebook ✓" : "Word updated ✓");
            d.dismiss();
        });
        row.addView(save, new LinearLayout.LayoutParams(0, dp(46), 1f));
        Button cancel = pillButton("Cancel", SURFACE2, TEXT);
        cancel.setOnClickListener(v -> d.dismiss());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        cp.setMargins(dp(8), 0, 0, 0);
        row.addView(cancel, cp);
        box.addView(row);

        d.setContentView(box);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            d.getWindow().setLayout((int) (dm.widthPixels * 0.94), (int) (dm.heightPixels * 0.88));
        }
        d.show();
    }

    // --------------------------------------------------------- Online lookup
    private void onlineLookup(final String q) {
        Toast.makeText(this, "Searching online…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String enc = URLEncoder.encode(q.toLowerCase(), "UTF-8");
                HttpURLConnection c = (HttpURLConnection) new URL(
                    "https://api.dictionaryapi.dev/api/v2/entries/en/" + enc).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                if (c.getResponseCode() != 200) throw new Exception("not found");
                BufferedReader br = new BufferedReader(new InputStreamReader(
                    c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                JSONObject root = new JSONArray(sb.toString()).getJSONObject(0);
                String phon = root.optString("phonetic", "");
                if (phon.isEmpty()) {
                    JSONArray ph = root.optJSONArray("phonetics");
                    if (ph != null && ph.length() > 0) phon = ph.getJSONObject(0).optString("text", "");
                }
                JSONObject meaning = root.getJSONArray("meanings").getJSONObject(0);
                JSONObject def0 = meaning.getJSONArray("definitions").getJSONObject(0);
                final String fPhon = phon;
                final String fPos = meaning.optString("partOfSpeech", "");
                final String fDef = def0.optString("definition", "");
                final String fEx = def0.optString("example", "");
                ui.post(() -> {
                    String msg = (fPhon.isEmpty() ? "" : fPhon + "\n")
                        + (fPos.isEmpty() ? "" : "(" + fPos + ") ")
                        + fDef
                        + (fEx.isEmpty() ? "" : "\n\nExample: " + fEx)
                        + "\n\nOnline result — this word is not in your offline library yet.";
                    new AlertDialog.Builder(this)
                        .setTitle(q)
                        .setMessage(msg)
                        .setPositiveButton("OK", null)
                        .show();
                });
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this,
                    "No online result — check your internet and spelling", Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    // ---------------------------------------------------------- Update check
    private void checkUpdate() {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                    "https://api.github.com/repos/dipu69-star/english-vocabulary/releases/latest")
                    .openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.setRequestProperty("User-Agent", "EnglishVocabularyApp");
                if (c.getResponseCode() != 200) return;
                BufferedReader br = new BufferedReader(new InputStreamReader(
                    c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                String tag = new JSONObject(sb.toString()).optString("tag_name", "").replace("v", "");
                if (!tag.isEmpty() && newerThan(tag, APP_VERSION)) {
                    ui.post(() -> new AlertDialog.Builder(this)
                        .setTitle("Update available")
                        .setMessage("English Vocabulary " + tag + " is ready to download.")
                        .setPositiveButton("Download", (dlg, which) -> startActivity(new Intent(
                            Intent.ACTION_VIEW, Uri.parse(
                            "https://github.com/dipu69-star/english-vocabulary/releases/latest"))))
                        .setNegativeButton("Later", null)
                        .show());
                }
            } catch (Exception ignored) { }
        }).start();
    }

    private static boolean newerThan(String a, String b) {
        String[] pa = a.split("\\."), pb = b.split("\\.");
        for (int i = 0; i < Math.max(pa.length, pb.length); i++) {
            int x = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int y = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); }
        catch (Exception e) { return 0; }
    }

    // ------------------------------------------------- Cards: review + browse
    private View buildFlashPanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(10), dp(16), dp(10));

        // Mode toggle: SRS Review / free Browse
        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        trow.setGravity(Gravity.CENTER_VERTICAL);
        reviewChip = tv("🎯 Review", 13, TEXT, true);
        reviewChip.setGravity(Gravity.CENTER);
        reviewChip.setPadding(dp(14), dp(8), dp(14), dp(8));
        reviewChip.setOnClickListener(v -> setCardsMode("review"));
        trow.addView(reviewChip);
        browseChip = tv("🃏 Browse", 13, TEXT, true);
        browseChip.setGravity(Gravity.CENTER);
        browseChip.setPadding(dp(14), dp(8), dp(14), dp(8));
        browseChip.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
        browseChip.setOnClickListener(v -> setCardsMode("browse"));
        LinearLayout.LayoutParams bcp = new LinearLayout.LayoutParams(-2, -2);
        bcp.setMargins(dp(8), 0, 0, 0);
        browseChip.setLayoutParams(bcp);
        trow.addView(browseChip);
        revInfo = tv("", 12.5f, MUTED, false);
        revInfo.setGravity(Gravity.RIGHT);
        trow.addView(revInfo, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(trow, lp(-1, -2, 0, 0, 0, 10));

        reviewBox = new LinearLayout(this);
        reviewBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(reviewBox, new LinearLayout.LayoutParams(-1, 0, 1f));

        browseBox = new LinearLayout(this);
        browseBox.setOrientation(LinearLayout.VERTICAL);
        browseBox.setVisibility(View.GONE);
        col.addView(browseBox, new LinearLayout.LayoutParams(-1, 0, 1f));
        buildBrowseInto(browseBox);
        styleCardsToggle();
        return col;
    }

    private void styleCardsToggle() {
        boolean rev = "review".equals(cardsMode);
        if (reviewChip != null) {
            reviewChip.setBackground(rounded(rev ? ACCENT : SURFACE2, 999));
            reviewChip.setTextColor(rev ? ON_ACCENT : TEXT);
        }
        if (browseChip != null) {
            browseChip.setBackground(rounded(!rev ? ACCENT : SURFACE2, 999));
            browseChip.setTextColor(!rev ? ON_ACCENT : TEXT);
        }
    }

    private void setCardsMode(String mode) {
        cardsMode = mode;
        styleCardsToggle();
        refreshCards();
    }

    private void refreshCards() {
        if (reviewBox == null) return;
        boolean rev = "review".equals(cardsMode);
        reviewBox.setVisibility(rev ? View.VISIBLE : View.GONE);
        browseBox.setVisibility(rev ? View.GONE : View.VISIBLE);
        if (rev) {
            buildReviewQueue();
            renderReview();
        } else {
            revInfo.setText("");
            renderFlash();
        }
    }

    // ------------------------------------------------------------ SRS review
    /** Queue = words due today, then up to the daily-goal count of brand-new words. */
    private void buildReviewQueue() {
        reviewQueue = new ArrayList<>();
        revIdx = 0;
        revFlipped = false;
        long today = LearnDb.today();
        for (String name : db.dueWordNames(today)) {
            Word w = findWord(name);
            if (w != null && !reviewQueue.contains(w)) reviewQueue.add(w);
        }
        int goal = prefs.getInt("goal", 10);
        int added = 0;
        for (Word w : combined) {
            if (added >= goal) break;
            if (!db.hasProgress(w.w)) {
                reviewQueue.add(w);
                added++;
            }
        }
    }

    private String intervalText(int days) {
        if (days <= 0) return "today";
        if (days == 1) return "1 day";
        return days + " days";
    }

    private void renderReview() {
        reviewBox.removeAllViews();
        long today = LearnDb.today();
        revInfo.setText("Due today: " + db.dueCount(today));
        if (reviewQueue.isEmpty()) {
            TextView m = tv("🎉 Nothing to review right now.\nNew words will join your queue each day.",
                15, MUTED, false);
            m.setGravity(Gravity.CENTER);
            m.setPadding(0, dp(36), 0, dp(14));
            reviewBox.addView(m);
            Button b = pillButton("Browse cards instead", SURFACE2, TEXT);
            b.setOnClickListener(v -> setCardsMode("browse"));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, dp(44));
            bp.gravity = Gravity.CENTER_HORIZONTAL;
            reviewBox.addView(b, bp);
            return;
        }
        if (revIdx >= reviewQueue.size()) {
            TextView m = tv("🎉 Review complete!\nYou reviewed " + reviewQueue.size() + " cards.",
                16, TEXT, true);
            m.setGravity(Gravity.CENTER);
            m.setPadding(0, dp(36), 0, dp(14));
            reviewBox.addView(m);
            Button b = pillButton("Check again", ACCENT, ON_ACCENT);
            b.setOnClickListener(v -> {
                buildReviewQueue();
                renderReview();
            });
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, dp(46));
            bp.gravity = Gravity.CENTER_HORIZONTAL;
            reviewBox.addView(b, bp);
            return;
        }

        final Word w = reviewQueue.get(revIdx);
        TextView pos = tv("Card " + (revIdx + 1) + " / " + reviewQueue.size(), 13, MUTED, true);
        reviewBox.addView(pos, lp(-1, -2, 0, 0, 0, 10));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(cardBg(SURFACE, 20));
        card.setPadding(dp(22), dp(26), dp(22), dp(26));
        card.setMinimumHeight(dp(230));
        if (!revFlipped) {
            TextView t1 = tv(w.w, 30, TEXT, true);
            t1.setGravity(Gravity.CENTER);
            card.addView(t1);
            TextView t2 = tv(w.ipa + " • " + w.bp, 14.5f, MUTED, false);
            t2.setGravity(Gravity.CENTER);
            t2.setPadding(0, dp(8), 0, 0);
            card.addView(t2);
            TextView t3 = tv(w.pos + " • " + WordData.levelBand(w.lvl), 13, MUTED, false);
            t3.setGravity(Gravity.CENTER);
            t3.setPadding(0, dp(4), 0, 0);
            card.addView(t3);
            Button listen = pillButton("🔊 Listen", SURFACE2, TEXT);
            listen.setOnClickListener(v -> speak(w.w, listen));
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, dp(40));
            ll.setMargins(0, dp(14), 0, 0);
            ll.gravity = Gravity.CENTER_HORIZONTAL;
            card.addView(listen, ll);
            TextView hint = tv("Tap the card to see the meaning", 12, HINT, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(14), 0, 0);
            card.addView(hint);
            card.setOnClickListener(v -> {
                revFlipped = true;
                renderReview();
            });
        } else {
            TextView t1 = tv(w.bn, 21, ACCENT, true);
            t1.setGravity(Gravity.CENTER);
            card.addView(t1);
            TextView t2 = tv(w.def, 14.5f, BODY, false);
            t2.setGravity(Gravity.CENTER);
            t2.setPadding(0, dp(8), 0, 0);
            card.addView(t2);
            if (!w.ex.isEmpty()) {
                TextView t3 = tv("“" + w.ex + "”\n" + w.exBn, 13.5f, MUTED, false);
                t3.setGravity(Gravity.CENTER);
                t3.setPadding(0, dp(10), 0, 0);
                card.addView(t3);
            }
            TextView hint = tv("How well did you remember it?", 12, HINT, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(14), 0, 0);
            card.addView(hint);
        }
        reviewBox.addView(card, lp(-1, -2, 0, 0, 0, 12));

        if (revFlipped) {
            // Grading row with the interval each grade would schedule
            LearnDb.Prog p = db.getProgress(w.w);
            final double e = p == null ? Srs.DEFAULT_EASE : p.ease;
            final int iv = p == null ? 0 : p.interval;
            final int rp = p == null ? 0 : p.reps;
            String[] names = {"Again", "Hard", "Good", "Easy"};
            int[] grades = {Srs.AGAIN, Srs.HARD, Srs.GOOD, Srs.EASY};
            int[] colors = {RED, GOLD, ACCENT, ACCENT};
            LinearLayout grow = new LinearLayout(this);
            grow.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < 4; i++) {
                final int grade = grades[i];
                Srs.Result r = Srs.next(e, iv, rp, grade);
                Button gb = pillButton(names[i] + "\n" + intervalText(r.interval),
                    SURFACE2, colors[i]);
                gb.setTextSize(12.5f);
                gb.setOnClickListener(v -> gradeWord(grade));
                LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(0, dp(52), 1f);
                if (i > 0) gp.setMargins(dp(7), 0, 0, 0);
                grow.addView(gb, gp);
            }
            reviewBox.addView(grow);
        }
    }

    private void gradeWord(int grade) {
        if (revIdx >= reviewQueue.size()) return;
        Word w = reviewQueue.get(revIdx);
        LearnDb.Prog p = db.getProgress(w.w);
        double e = p == null ? Srs.DEFAULT_EASE : p.ease;
        int iv = p == null ? 0 : p.interval;
        int rp = p == null ? 0 : p.reps;
        Srs.Result r = Srs.next(e, iv, rp, grade);
        long today = LearnDb.today();
        db.saveProgress(w.w, r.ease, r.interval, r.reps, today + r.interval, r.state);
        db.bump(today, "reviews");
        if (rp == 0 && (grade == Srs.GOOD || grade == Srs.EASY)) db.bump(today, "learned");
        revIdx++;
        revFlipped = false;
        renderReview();
    }

    // --------------------------------------------------------- Browse mode
    private void buildBrowseInto(LinearLayout col) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        flashPos = tv("", 13, MUTED, true);
        top.addView(flashPos, new LinearLayout.LayoutParams(0, -2, 1f));
        flashKnown = tv("", 13, GOLD, true);
        flashKnown.setGravity(Gravity.RIGHT);
        top.addView(flashKnown, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(top, lp(-1, -2, 0, 0, 0, 10));

        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(cardBg(SURFACE, 20));
        card.setPadding(dp(22), dp(26), dp(22), dp(26));
        card.setMinimumHeight(dp(250));
        card.setOnClickListener(v -> {
            flashFlipped = !flashFlipped;
            card.animate().scaleX(0f).setDuration(90).withEndAction(() -> {
                renderFlashInto(card);
                card.animate().scaleX(1f).setDuration(120).start();
            }).start();
        });
        col.addView(card, lp(-1, -2, 0, 0, 0, 12));
        flashCardParent = card;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button prev = pillButton("◀ Prev", SURFACE2, TEXT);
        prev.setOnClickListener(v -> {
            if (!flashList.isEmpty()) {
                flashIdx = (flashIdx - 1 + flashList.size()) % flashList.size();
                flashFlipped = false;
                renderFlash();
            }
        });
        row.addView(prev, new LinearLayout.LayoutParams(0, dp(46), 1f));
        Button know = pillButton("✓ I know this", ACCENT, ON_ACCENT);
        know.setOnClickListener(v -> {
            prefs.edit().putInt("known", prefs.getInt("known", 0) + 1).apply();
            if (!flashList.isEmpty()) {
                flashIdx = (flashIdx + 1) % flashList.size();
                flashFlipped = false;
            }
            renderFlash();
        });
        LinearLayout.LayoutParams k2 = new LinearLayout.LayoutParams(0, dp(46), 1.2f);
        k2.setMargins(dp(8), 0, dp(8), 0);
        row.addView(know, k2);
        Button next = pillButton("Next ▶", SURFACE2, TEXT);
        next.setOnClickListener(v -> {
            if (!flashList.isEmpty()) {
                flashIdx = (flashIdx + 1) % flashList.size();
                flashFlipped = false;
                renderFlash();
            }
        });
        row.addView(next, new LinearLayout.LayoutParams(0, dp(46), 1f));
        col.addView(row);

        flashShuffleBtn = pillButton("🔀 Shuffle: Off", SURFACE2, MUTED);
        flashShuffleBtn.setOnClickListener(v -> {
            flashShuffle = !flashShuffle;
            flashList = new ArrayList<>(combined);
            if (flashShuffle) Collections.shuffle(flashList, new Random());
            flashIdx = 0;
            flashFlipped = false;
            renderFlash();
        });
        LinearLayout.LayoutParams s2 = new LinearLayout.LayoutParams(-2, dp(40));
        s2.gravity = Gravity.CENTER_HORIZONTAL;
        s2.setMargins(0, dp(10), 0, 0);
        col.addView(flashShuffleBtn, s2);
    }

    private void renderFlash() {
        if (flashCardParent != null) renderFlashInto(flashCardParent);
        if (flashShuffleBtn != null)
            flashShuffleBtn.setText(flashShuffle ? "🔀 Shuffle: On" : "🔀 Shuffle: Off");
    }

    private void renderFlashInto(LinearLayout card) {
        card.removeAllViews();
        if (flashList.isEmpty()) return;
        Word w = flashList.get(((flashIdx % flashList.size()) + flashList.size()) % flashList.size());
        flashPos.setText(((flashIdx % flashList.size()) + flashList.size()) % flashList.size() + 1
            + " / " + flashList.size());
        flashKnown.setText("Learned so far: " + prefs.getInt("known", 0) + " words");
        if (!flashFlipped) {
            TextView t1 = tv(w.w, 30, TEXT, true);
            t1.setGravity(Gravity.CENTER);
            card.addView(t1);
            TextView t2 = tv(w.ipa + " • " + w.bp, 14.5f, MUTED, false);
            t2.setGravity(Gravity.CENTER);
            t2.setPadding(0, dp(8), 0, 0);
            card.addView(t2);
            TextView t3 = tv(w.pos + " • " + WordData.levelBand(w.lvl), 13, MUTED, false);
            t3.setGravity(Gravity.CENTER);
            t3.setPadding(0, dp(4), 0, 0);
            card.addView(t3);
            TextView hint = tv("Tap to see the meaning", 12, HINT, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(18), 0, 0);
            card.addView(hint);
        } else {
            TextView t1 = tv(w.bn, 21, ACCENT, true);
            t1.setGravity(Gravity.CENTER);
            card.addView(t1);
            TextView t2 = tv(w.def, 14.5f, BODY, false);
            t2.setGravity(Gravity.CENTER);
            t2.setPadding(0, dp(8), 0, 0);
            card.addView(t2);
            TextView t3 = tv("“" + w.ex + "”\n" + w.exBn, 13.5f, MUTED, false);
            t3.setGravity(Gravity.CENTER);
            t3.setPadding(0, dp(10), 0, 0);
            card.addView(t3);
            TextView hint = tv("Tap to go back to the word", 12, HINT, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, dp(18), 0, 0);
            card.addView(hint);
        }
    }

    // ------------------------------------------------------------------ Quiz
    private View buildQuizPanel() {
        ScrollView sv = new ScrollView(this);
        quizBox = new LinearLayout(this);
        quizBox.setOrientation(LinearLayout.VERTICAL);
        quizBox.setPadding(dp(16), dp(12), dp(16), dp(16));
        sv.addView(quizBox);
        renderQuizHome();
        return sv;
    }

    private void renderQuizHome() {
        cancelAutoNext();
        quizBox.removeAllViews();
        TextView t = tv("❓ Vocabulary Quiz", 20, TEXT, true);
        t.setGravity(Gravity.CENTER);
        quizBox.addView(t);
        int[] qt = db.quizTotals();
        String summary = "Quizzes taken: " + db.quizCount()
            + (qt[0] > 0 ? "  •  Accuracy: " + Math.round(100.0 * qt[1] / qt[0]) + "%" : "")
            + "\nBest score: " + prefs.getInt("quizBest", 0);
        TextView d = tv(summary, 13.5f, MUTED, false);
        d.setGravity(Gravity.CENTER);
        d.setPadding(0, dp(6), 0, dp(4));
        quizBox.addView(d);

        quizBox.addView(sectionTitle("MODE"));
        HorizontalScrollView mhs = new HorizontalScrollView(this);
        mhs.setHorizontalScrollBarEnabled(false);
        mhs.addView(chipGroup(
            new String[]{"Mixed", "English→Bangla", "Bangla→English", "Synonyms",
                "Antonyms", "Fill in the Blank", "Spelling", "Listening"},
            new String[]{"mixed", "enbn", "bnen", "syn", "ant", "fill", "spell", "listen"},
            quizModeSel, v -> quizModeSel = v));
        quizBox.addView(mhs);

        quizBox.addView(sectionTitle("QUESTIONS"));
        quizBox.addView(chipGroup(
            new String[]{"5", "10", "20"},
            new String[]{"5", "10", "20"},
            String.valueOf(quizCountSel), v -> quizCountSel = Integer.parseInt(v)));

        quizBox.addView(sectionTitle("AUTO-NEXT (AFTER ANSWERING)"));
        quizBox.addView(chipGroup(
            new String[]{"Off", "2s", "3s", "5s"},
            new String[]{"0", "2", "3", "5"},
            String.valueOf(autoNextSeconds()),
            v -> prefs.edit().putInt("quizAutoNext", Integer.parseInt(v)).apply()));

        quizBox.addView(sectionTitle("LEVEL"));
        HorizontalScrollView lhs = new HorizontalScrollView(this);
        lhs.setHorizontalScrollBarEnabled(false);
        lhs.addView(chipGroup(
            new String[]{"All levels", "Beginner (A1–A2)", "Intermediate (B1–B2)", "Advanced (C1)"},
            new String[]{"all", "Beginner", "Intermediate", "Advanced"},
            quizLevelSel, v -> quizLevelSel = v));
        quizBox.addView(lhs);

        quizBox.addView(sectionTitle("CATEGORY"));
        List<String> cl = new ArrayList<>(), cv = new ArrayList<>();
        cl.add("All");
        cv.add("all");
        for (WordData.Cat c : WordData.CATS) {
            if ("all".equals(c.id)) continue;
            cl.add(c.en);
            cv.add(c.id);
        }
        HorizontalScrollView chs = new HorizontalScrollView(this);
        chs.setHorizontalScrollBarEnabled(false);
        chs.addView(chipGroup(cl.toArray(new String[0]), cv.toArray(new String[0]),
            quizCatSel, v -> quizCatSel = v));
        quizBox.addView(chs);

        Button start = pillButton("Start Quiz", ACCENT, ON_ACCENT);
        start.setOnClickListener(v -> startQuiz(null, quizModeSel));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, dp(50));
        sp.setMargins(0, dp(18), 0, 0);
        quizBox.addView(start, sp);
    }

    private static String firstSyn(String syn) {
        if (syn == null) return "";
        return syn.split(",")[0].trim();
    }

    private static String firstAnt(String ant) {
        if (ant == null) return "";
        return ant.split(",")[0].trim();
    }

    /** Example sentence with the target word blanked out, or null when the word
     *  does not occur in its own example (whole-word, case-insensitive). */
    private static String blankOut(Word w) {
        if (w.ex == null || w.ex.isEmpty() || w.w.isEmpty()) return null;
        Pattern p = Pattern.compile("(?i)\\b" + Pattern.quote(w.w) + "\\b");
        if (!p.matcher(w.ex).find()) return null;
        return p.matcher(w.ex).replaceAll("_____");
    }

    /** 3 distinct wrong options (plus the correct one), shuffled. Distractors
     *  are always different from the correct answer and from each other. */
    private List<String> distinctOptions(List<Word> pool, Word self, Random rnd,
                                         OptMap map, String correct) {
        List<String> wrong = collectWrong(pool, self, rnd, map, correct, new HashSet<>());
        if (wrong.size() < 3 && pool != combined) {
            Set<String> used = new HashSet<>();
            used.add(correct);
            used.addAll(wrong);
            wrong.addAll(collectWrong(combined, self, rnd, map, correct, used));
        }
        List<String> opts = new ArrayList<>();
        opts.add(correct);
        opts.addAll(wrong);
        Collections.shuffle(opts, rnd);
        return opts;
    }

    private List<String> collectWrong(List<Word> pool, Word self, Random rnd,
                                      OptMap map, String correct, Set<String> used) {
        used.add(correct);
        List<String> wrong = new ArrayList<>();
        List<Word> cands = new ArrayList<>(pool);
        Collections.shuffle(cands, rnd);
        for (Word x : cands) {
            if (wrong.size() >= 3) break;
            if (x == self) continue;
            String s = map.of(x);
            if (s == null || s.isEmpty() || used.contains(s)) continue;
            used.add(s);
            wrong.add(s);
        }
        return wrong;
    }

    private Q makeQ(Word w, String mode, List<Word> dpool, Random rnd) {
        Q q = new Q();
        q.w = w;
        q.mode = mode;
        switch (mode) {
            case "bnen":
                q.correct = w.w;
                q.opts = distinctOptions(dpool, w, rnd, x -> x.w, w.w);
                break;
            case "syn":
                q.correct = firstSyn(w.syn);
                q.opts = distinctOptions(dpool, w, rnd, x -> firstSyn(x.syn), q.correct);
                break;
            case "ant":
                q.correct = firstAnt(w.ant);
                q.opts = distinctOptions(dpool, w, rnd, x -> firstAnt(x.ant), q.correct);
                break;
            case "fill":
                q.blanked = blankOut(w);
                q.correct = w.w;
                q.opts = distinctOptions(dpool, w, rnd, x -> x.w, w.w);
                break;
            case "spell":
                q.correct = w.w;
                q.opts = null;
                break;
            case "listen":
            case "enbn":
            default:
                q.correct = w.bn;
                q.opts = distinctOptions(dpool, w, rnd, x -> x.bn, w.bn);
                break;
        }
        return q;
    }

    private void startQuiz(List<Word> poolOverride, String mode) {
        qLogMode = poolOverride != null ? "challenge" : mode;
        String effMode = poolOverride != null ? "mixed" : mode;
        int want = poolOverride != null ? 5 : quizCountSel;
        Random rnd = new Random();

        List<Word> src = new ArrayList<>();
        if (poolOverride != null) {
            src.addAll(poolOverride);
        } else {
            for (Word w : combined) {
                if (!"all".equals(quizCatSel) && !w.cat.equals(quizCatSel)) continue;
                if (!"all".equals(quizLevelSel) && !w.lvl.equals(quizLevelSel)) continue;
                src.add(w);
            }
        }
        List<Word> dpool = src.size() >= 8 ? src : combined;

        List<Word> shuffled = new ArrayList<>(src);
        Collections.shuffle(shuffled, rnd);
        List<Word> picked = new ArrayList<>();
        for (Word w : shuffled) {
            if (picked.size() >= want) break;
            if ("syn".equals(effMode) && firstSyn(w.syn).isEmpty()) continue;
            if ("ant".equals(effMode) && firstAnt(w.ant).isEmpty()) continue;
            if ("fill".equals(effMode) && blankOut(w) == null) continue;
            picked.add(w);
        }
        if (picked.isEmpty()) {
            toast("No words match these settings — try another category or level");
            renderQuizHome();
            return;
        }
        qs = new ArrayList<>();
        for (Word w : picked) {
            String m = effMode;
            if ("mixed".equals(m)) {
                String[] modes = {"enbn", "bnen", "syn", "ant", "fill"};
                m = modes[rnd.nextInt(modes.length)];
                if ("syn".equals(m) && firstSyn(w.syn).isEmpty()) m = "enbn";
                if ("ant".equals(m) && firstAnt(w.ant).isEmpty()) m = "enbn";
                if ("fill".equals(m) && blankOut(w) == null) m = "enbn";
            }
            qs.add(makeQ(w, m, dpool, rnd));
        }
        qIdx = 0;
        qScore = 0;
        qLogged = false;
        quizFracShown = 0f;
        renderQuestion();
    }

    private String quizProgText() {
        int pct = qs.isEmpty() ? 0 : Math.round(100f * (qIdx + 1) / qs.size());
        return "Question " + (qIdx + 1) + " / " + qs.size()
            + "   •   Score: " + qScore + "   •   " + pct + "%";
    }

    private void renderQuestion() {
        cancelAutoNext();
        quizBox.removeAllViews();
        qAnswered = false;
        final Q q = qs.get(qIdx);
        final Word w = q.w;
        final TextView prog = tv(quizProgText(), 13, MUTED, true);
        quizBox.addView(prog);
        QuizBar bar = new QuizBar(this, SURFACE2, ACCENT);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(10));
        bp.setMargins(0, dp(8), 0, dp(14));
        quizBox.addView(bar, bp);
        final float targetFrac = qs.isEmpty() ? 0f : (qIdx + 1f) / qs.size();
        bar.frac = quizFracShown;
        bar.post(() -> {
            bar.setTarget(targetFrac);
            quizFracShown = targetFrac;
        });

        final TextView resultLine = tv("", 15, TEXT, true);
        resultLine.setVisibility(View.GONE);
        resultLine.setPadding(0, dp(10), 0, 0);
        final TextView explain = tv("", 13.5f, BODY, false);
        explain.setBackground(cardBg(SURFACE, 12));
        explain.setPadding(dp(14), dp(10), dp(14), dp(10));
        explain.setVisibility(View.GONE);
        final String nextBase = qIdx + 1 < qs.size() ? "Next ➜" : "See result 🎉";
        final Button nextB = pillButton(nextBase, ACCENT, ON_ACCENT);
        nextB.setVisibility(View.GONE);
        nextB.setOnClickListener(v -> advanceQuiz());
        final Runnable showExplain = () -> {
            explain.setText("💡 " + w.def + (w.ex.isEmpty() ? "" : "\n“" + w.ex + "” — " + w.exBn));
            explain.setVisibility(View.VISIBLE);
            nextB.setVisibility(View.VISIBLE);
            scheduleAutoNext(nextB, nextBase);
        };

        // ---- prompt area per mode
        if ("spell".equals(q.mode)) {
            TextView bnT = tv(w.bn, 21, ACCENT, true);
            quizBox.addView(bnT);
            TextView ipaT = tv(w.ipa + " • " + w.bp, 13.5f, MUTED, false);
            ipaT.setPadding(0, dp(3), 0, dp(8));
            quizBox.addView(ipaT);
            Button listen = pillButton("🔊 Listen", SURFACE2, TEXT);
            listen.setOnClickListener(v -> speak(w.w, listen));
            quizBox.addView(listen, new LinearLayout.LayoutParams(-2, dp(42)));
            TextView prompt = tv("Type the English word:", 14.5f, MUTED, false);
            prompt.setPadding(0, dp(12), 0, dp(8));
            quizBox.addView(prompt);
            final EditText input = new EditText(this);
            input.setHint("Type here…");
            input.setHintTextColor(HINT);
            input.setTextColor(TEXT);
            input.setTextSize(16);
            input.setSingleLine(true);
            input.setBackground(rounded(SURFACE2, 12));
            input.setPadding(dp(14), 0, dp(14), 0);
            quizBox.addView(input, new LinearLayout.LayoutParams(-1, dp(50)));
            final Button check = pillButton("Check", ACCENT, ON_ACCENT);
            LinearLayout.LayoutParams cb = new LinearLayout.LayoutParams(-1, dp(48));
            cb.setMargins(0, dp(10), 0, 0);
            check.setOnClickListener(v -> {
                if (qAnswered) return;
                qAnswered = true;
                boolean right = input.getText().toString().trim().equalsIgnoreCase(w.w);
                if (right) qScore++;
                input.setEnabled(false);
                check.setEnabled(false);
                resultLine.setText(right ? "✓ Correct!" : "✗ The word was: " + w.w);
                resultLine.setTextColor(right ? ACCENT : RED);
                resultLine.setVisibility(View.VISIBLE);
                prog.setText(quizProgText() + (right ? "   ✓" : "   ✗"));
                showExplain.run();
            });
            quizBox.addView(check, cb);
        } else if ("bnen".equals(q.mode)) {
            TextView bnT = tv(w.bn, 22, ACCENT, true);
            quizBox.addView(bnT);
            TextView prompt = tv("Which English word has this meaning?", 14.5f, MUTED, false);
            prompt.setPadding(0, dp(4), 0, dp(12));
            quizBox.addView(prompt);
        } else if ("fill".equals(q.mode)) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(cardBg(SURFACE, 14));
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            card.addView(tv(q.blanked, 16.5f, TEXT, false));
            if (!w.exBn.isEmpty()) {
                TextView hint = tv("Hint: " + w.exBn, 12.5f, MUTED, false);
                hint.setPadding(0, dp(8), 0, 0);
                card.addView(hint);
            }
            quizBox.addView(card);
            TextView prompt = tv("Fill in the blank — pick the missing word.", 14.5f, MUTED, false);
            prompt.setPadding(0, dp(10), 0, dp(12));
            quizBox.addView(prompt);
        } else {
            // enbn / syn / listen share the word-row prompt (listen hides the word)
            LinearLayout wrow = new LinearLayout(this);
            wrow.setOrientation(LinearLayout.HORIZONTAL);
            wrow.setGravity(Gravity.CENTER_VERTICAL);
            if ("listen".equals(q.mode)) {
                Button listen = pillButton("🔊 Listen to the word", ACCENT, ON_ACCENT);
                listen.setOnClickListener(v -> speak(w.w, listen));
                wrow.addView(listen, new LinearLayout.LayoutParams(0, dp(46), 1f));
                ui.postDelayed(() -> speak(w.w, listen), 400);
            } else {
                TextView word = tv(w.w, 26, TEXT, true);
                wrow.addView(word, new LinearLayout.LayoutParams(0, -2, 1f));
                Button listen = pillButton("🔊", SURFACE2, TEXT);
                listen.setOnClickListener(v -> speak(w.w, listen));
                wrow.addView(listen, new LinearLayout.LayoutParams(dp(56), dp(40)));
            }
            quizBox.addView(wrow);
            String promptText = "syn".equals(q.mode)
                ? "Which word is a synonym of “" + w.w + "”?"
                : "ant".equals(q.mode)
                    ? "এর বিপরীত শব্দ কোনটি?"
                    : "listen".equals(q.mode)
                        ? "Listen — what does it mean in Bangla?"
                        : "এর বাংলা অর্থ কোনটি?";
            TextView prompt = tv(promptText, 14.5f, MUTED, false);
            prompt.setPadding(0, dp(4), 0, dp(12));
            quizBox.addView(prompt);
        }

        // ---- MCQ options (all modes except spelling)
        if (q.opts != null) {
            final List<Button> btns = new ArrayList<>();
            for (final String opt : q.opts) {
                final Button b = pillButton(opt, SURFACE2, TEXT);
                b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
                b.setPadding(dp(16), 0, dp(16), 0);
                LinearLayout.LayoutParams ob = new LinearLayout.LayoutParams(-1, dp(52));
                ob.setMargins(0, 0, 0, dp(9));
                b.setOnClickListener(v -> {
                    if (qAnswered) return;
                    qAnswered = true;
                    boolean right = opt.equals(q.correct);
                    if (right) qScore++;
                    for (Button x : btns) {
                        x.setEnabled(false);
                        if (x.getText().toString().equals(q.correct)) {
                            x.setBackground(rounded(ACCENT, 999));
                            x.setTextColor(ON_ACCENT);
                        } else if (x == b && !right) {
                            x.setBackground(rounded(RED, 999));
                            x.setTextColor(Color.WHITE);
                        }
                    }
                    resultLine.setText(right ? "✓ Correct!" : "✗ Correct answer: " + q.correct);
                    resultLine.setTextColor(right ? ACCENT : RED);
                    resultLine.setVisibility(View.VISIBLE);
                    prog.setText(quizProgText() + (right ? "   ✓" : "   ✗"));
                    showExplain.run();
                });
                btns.add(b);
                quizBox.addView(b, ob);
            }
        }

        quizBox.addView(resultLine);
        LinearLayout.LayoutParams eb = new LinearLayout.LayoutParams(-1, -2);
        eb.setMargins(0, dp(10), 0, 0);
        quizBox.addView(explain, eb);
        LinearLayout.LayoutParams nb = new LinearLayout.LayoutParams(-1, dp(50));
        nb.setMargins(0, dp(10), 0, 0);
        quizBox.addView(nextB, nb);
    }

    private void renderQuizResult() {
        cancelAutoNext();
        if (!qLogged) {
            qLogged = true;
            db.logQuiz(System.currentTimeMillis(), qLogMode, qs.size(), qScore);
            db.bump(LearnDb.today(), "quizzes");
        }
        quizBox.removeAllViews();
        int best = Math.max(prefs.getInt("quizBest", 0), qScore);
        prefs.edit().putInt("quizBest", best).apply();
        TextView e = tv("🎉", 42, TEXT, false);
        e.setGravity(Gravity.CENTER);
        quizBox.addView(e);
        TextView t = tv("Quiz complete!", 20, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(6), 0, 0);
        quizBox.addView(t);
        int pct = qs.isEmpty() ? 0 : Math.round(100f * qScore / qs.size());
        TextView s = tv("Your score: " + qScore + " / " + qs.size() + "  (" + pct + "%)"
            + "\nMode: " + qLogMode + "  •  Best score: " + best, 15, MUTED, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(8), 0, dp(18));
        quizBox.addView(s);
        Button again = pillButton("Play again", ACCENT, ON_ACCENT);
        again.setOnClickListener(v -> startQuiz(null, quizModeSel));
        quizBox.addView(again, new LinearLayout.LayoutParams(-1, dp(50)));
        Button setup = pillButton("Change settings", SURFACE2, TEXT);
        setup.setOnClickListener(v -> renderQuizHome());
        LinearLayout.LayoutParams hb = new LinearLayout.LayoutParams(-1, dp(50));
        hb.setMargins(0, dp(9), 0, 0);
        quizBox.addView(setup, hb);
    }

    // -------------------------------------------------------------- Settings
    private String aboutText() {
        String s = "English Vocabulary\nVersion " + APP_VERSION
            + " (build 7)\nWords: " + data.words.size() + " in the library + "
            + customWords.size() + " in your notebook\nPackage: io.github.dipu69_star.twa"
            + "\nWorks fully offline. No ads, no tracking.";
        if (Content.loaded) {
            s += "\nLearn more — Grammar topics: " + Content.grammar.size()
                + " • Idioms: " + Content.idioms.size()
                + " • Phrasal verbs: " + Content.phrasals.size()
                + " • Dialogues: " + Content.dialogues.size();
        }
        return s;
    }

    private void showSettings() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(BG);
        box.setPadding(dp(18), dp(14), dp(18), dp(16));

        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = tv("⚙ Settings", 19, TEXT, true);
        headRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = tv("✕", 18, MUTED, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(10), dp(6), dp(10), dp(6));
        close.setOnClickListener(v -> d.dismiss());
        headRow.addView(close);
        box.addView(headRow);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);

        form.addView(sectionTitle("THEME"));
        form.addView(chipGroup(
            new String[]{"System", "Dark", "Light"},
            new String[]{"system", "dark", "light"},
            prefs.getString("theme", "system"),
            v -> {
                prefs.edit().putString("theme", v).apply();
                d.dismiss();
                recreate();
            }));

        form.addView(sectionTitle("PRONUNCIATION"));
        form.addView(tv("Accent", 12.5f, MUTED, false));
        form.addView(chipGroup(
            new String[]{"American (US)", "British (UK)"},
            new String[]{"US", "UK"},
            prefs.getString("accent", "US"),
            v -> {
                prefs.edit().putString("accent", v).apply();
                toast("Accent: " + v);
            }));
        TextView spdLabel = tv("Speech speed", 12.5f, MUTED, false);
        spdLabel.setPadding(0, dp(8), 0, 0);
        form.addView(spdLabel);
        form.addView(chipGroup(
            new String[]{"Normal", "Slow"},
            new String[]{"normal", "slow"},
            prefs.getString("speed", "normal"),
            v -> {
                prefs.edit().putString("speed", v).apply();
                toast("Speed: " + v);
            }));

        form.addView(sectionTitle("LEARNING"));
        form.addView(tv("Daily goal (words)", 12.5f, MUTED, false));
        form.addView(chipGroup(
            new String[]{"5", "10", "20", "30"},
            new String[]{"5", "10", "20", "30"},
            String.valueOf(prefs.getInt("goal", 10)),
            v -> {
                prefs.edit().putInt("goal", Integer.parseInt(v)).apply();
                toast("Daily goal: " + v);
            }));
        TextView dlLabel = tv("Default level filter", 12.5f, MUTED, false);
        dlLabel.setPadding(0, dp(8), 0, 0);
        form.addView(dlLabel);
        form.addView(chipGroup(
            new String[]{"All levels", "Beginner", "Intermediate", "Advanced"},
            new String[]{"all", "Beginner", "Intermediate", "Advanced"},
            prefs.getString("defLevel", "all"),
            v -> {
                prefs.edit().putString("defLevel", v).apply();
                selLevel = v;
                styleChips();
                refreshLibrary();
                toast("Default level set");
            }));

        form.addView(sectionTitle("DATA"));
        Button exportB = pillButton("⬇  Backup — export JSON", SURFACE2, TEXT);
        exportB.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        exportB.setPadding(dp(16), 0, dp(16), 0);
        exportB.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "english-vocabulary-backup.json");
            startActivityForResult(i, REQ_EXPORT);
        });
        form.addView(exportB, settingsBtnLp());
        Button restoreB = pillButton("⬆  Restore from backup", SURFACE2, TEXT);
        restoreB.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        restoreB.setPadding(dp(16), 0, dp(16), 0);
        restoreB.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_RESTORE);
        });
        form.addView(restoreB, settingsBtnLp());
        Button importB = pillButton("📥  Import vocabulary batch (JSON / CSV)", SURFACE2, TEXT);
        importB.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        importB.setPadding(dp(16), 0, dp(16), 0);
        importB.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        });
        form.addView(importB, settingsBtnLp());
        Button clearB = pillButton("🧹  Clear search history", SURFACE2, RED);
        clearB.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        clearB.setPadding(dp(16), 0, dp(16), 0);
        clearB.setOnClickListener(v -> {
            db.clearSearches();
            refreshHistory();
            toast("Search history cleared");
        });
        form.addView(clearB, settingsBtnLp());

        form.addView(sectionTitle("ABOUT"));
        aboutView = tv(aboutText(), 13.5f, MUTED, false);
        aboutView.setLineSpacing(0, 1.25f);
        form.addView(aboutView);
        ensureContent(() -> { if (aboutView != null) aboutView.setText(aboutText()); });

        ScrollView sv = new ScrollView(this);
        sv.addView(form);
        box.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        d.setContentView(box);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(new ColorDrawable(BG));
            d.getWindow().setLayout(-1, -1);
        }
        d.setOnDismissListener(x -> aboutView = null);
        d.show();
    }

    private LinearLayout.LayoutParams settingsBtnLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(50));
        p.setMargins(0, 0, 0, dp(9));
        return p;
    }

    // ------------------------------------------- Backup / restore / import
    @Override
    protected void onActivityResult(int req, int res, Intent dataI) {
        super.onActivityResult(req, res, dataI);
        if (res != RESULT_OK || dataI == null || dataI.getData() == null) return;
        final Uri uri = dataI.getData();
        if (req == REQ_EXPORT) {
            writeBackup(uri);
        } else if (req == REQ_RESTORE) {
            new Thread(() -> {
                try { applyRestore(readAllText(uri)); }
                catch (Exception e) {
                    ui.post(() -> toast("Restore failed — not a valid backup file"));
                }
            }).start();
        } else if (req == REQ_IMPORT) {
            new Thread(() -> {
                try { applyImport(readAllText(uri)); }
                catch (Exception e) {
                    ui.post(() -> toast("Import failed — invalid file"));
                }
            }).start();
        }
    }

    private String readAllText(Uri uri) throws Exception {
        InputStream is = getContentResolver().openInputStream(uri);
        if (is == null) throw new Exception("cannot open");
        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line).append('\n');
        br.close();
        return sb.toString();
    }

    private void writeBackup(final Uri uri) {
        new Thread(() -> {
            try {
                JSONObject root = new JSONObject();
                root.put("app", "English Vocabulary");
                root.put("version", APP_VERSION);
                JSONArray favArr = new JSONArray();
                for (String f : favs) favArr.put(f);
                root.put("favourites", favArr);
                root.put("known", prefs.getInt("known", 0));
                JSONObject st = new JSONObject();
                st.put("theme", prefs.getString("theme", "system"));
                st.put("accent", prefs.getString("accent", "US"));
                st.put("speed", prefs.getString("speed", "normal"));
                st.put("goal", prefs.getInt("goal", 10));
                st.put("defLevel", prefs.getString("defLevel", "all"));
                st.put("quizAutoNext", prefs.getInt("quizAutoNext", 3));
                root.put("settings", st);
                root.put("progress", db.progressArray());
                root.put("custom_words", db.customArray());
                root.put("quiz_log", db.quizArray());
                OutputStream os = getContentResolver().openOutputStream(uri);
                if (os == null) throw new Exception("cannot write");
                os.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                os.close();
                ui.post(() -> toast("Backup saved ✓"));
            } catch (Exception e) {
                ui.post(() -> toast("Backup failed: " + e.getMessage()));
            }
        }).start();
    }

    private void applyRestore(String text) throws Exception {
        JSONObject root = new JSONObject(text);
        if (!"English Vocabulary".equals(root.optString("app", "English Vocabulary"))
            && !root.has("favourites") && !root.has("progress")) {
            throw new Exception("not a backup");
        }
        JSONArray favArr = root.optJSONArray("favourites");
        if (favArr != null) {
            favs.clear();
            for (int i = 0; i < favArr.length(); i++) {
                String f = favArr.optString(i, "");
                if (!f.isEmpty()) favs.add(f);
            }
        }
        SharedPreferences.Editor ed = prefs.edit();
        ed.putStringSet("favs", new HashSet<>(favs));
        ed.putInt("known", root.optInt("known", prefs.getInt("known", 0)));
        JSONObject st = root.optJSONObject("settings");
        final boolean[] themeChanged = {false};
        if (st != null) {
            String newTheme = st.optString("theme", prefs.getString("theme", "system"));
            themeChanged[0] = !newTheme.equals(prefs.getString("theme", "system"));
            ed.putString("theme", newTheme);
            ed.putString("accent", st.optString("accent", "US"));
            ed.putString("speed", st.optString("speed", "normal"));
            ed.putInt("goal", st.optInt("goal", 10));
            ed.putString("defLevel", st.optString("defLevel", "all"));
            ed.putInt("quizAutoNext", st.optInt("quizAutoNext", prefs.getInt("quizAutoNext", 3)));
        }
        ed.apply();
        if (root.has("progress")) db.replaceProgress(root.optJSONArray("progress"));
        if (root.has("custom_words")) db.replaceCustoms(root.optJSONArray("custom_words"));
        if (root.has("quiz_log")) db.replaceQuizLog(root.optJSONArray("quiz_log"));
        ui.post(() -> {
            reloadCustoms();
            selLevel = prefs.getString("defLevel", "all");
            styleChips();
            refreshLibrary();
            refreshFavs();
            toast("Backup restored ✓");
            if (themeChanged[0]) recreate();
        });
    }

    /** Batch vocabulary import. JSON: array of 11-string arrays (words.js field
     *  order). CSV: same 11 columns. Rows need a word + a Bangla meaning;
     *  duplicates (library, notebook, or earlier in the file) are skipped. */
    private void applyImport(String text) throws Exception {
        List<String[]> rows = new ArrayList<>();
        String t = text.trim();
        if (t.startsWith("[")) {
            JSONArray arr = new JSONArray(t);
            for (int i = 0; i < arr.length(); i++) {
                JSONArray r = arr.optJSONArray(i);
                if (r == null) continue;
                String[] f = new String[r.length()];
                for (int k = 0; k < r.length(); k++) f[k] = r.optString(k, "");
                rows.add(f);
            }
        } else {
            rows = parseCsv(t);
        }
        Set<String> seen = new HashSet<>();
        for (Word w : data.words) seen.add(w.w.toLowerCase());
        for (Word w : customWords) seen.add(w.w.toLowerCase());
        int added = 0, skipped = 0;
        for (String[] r : rows) {
            if (r.length < 11) { skipped++; continue; }
            String[] f = new String[11];
            for (int k = 0; k < 11; k++) f[k] = r[k] == null ? "" : r[k].trim();
            if (f[0].isEmpty() || f[3].isEmpty()) { skipped++; continue; }
            if (!seen.add(f[0].toLowerCase())) { skipped++; continue; }
            if (!isKnownCat(f[5])) f[5] = "daily";
            if (!isKnownLevel(f[6])) f[6] = "Beginner";
            db.addCustom(f, "Imported");
            added++;
        }
        final int fAdded = added, fSkipped = skipped;
        ui.post(() -> {
            reloadCustoms();
            refreshLibrary();
            toast("Import done: " + fAdded + " added, " + fSkipped + " skipped");
        });
    }

    private static boolean isKnownCat(String id) {
        for (WordData.Cat c : WordData.CATS) {
            if (c.id.equals(id) && !"all".equals(id)) return true;
        }
        return false;
    }

    private static boolean isKnownLevel(String lvl) {
        return "Beginner".equals(lvl) || "Intermediate".equals(lvl) || "Advanced".equals(lvl);
    }

    /** Minimal CSV parser: comma-separated, double quotes protect commas and
     *  newlines, "" is an escaped quote. */
    static List<String[]> parseCsv(String text) {
        List<String[]> rows = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inQ) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        f.append('"');
                        i++;
                    } else {
                        inQ = false;
                    }
                } else {
                    f.append(c);
                }
            } else if (c == '"') {
                inQ = true;
            } else if (c == ',') {
                cur.add(f.toString());
                f.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                cur.add(f.toString());
                f.setLength(0);
                rows.add(cur.toArray(new String[0]));
                cur = new ArrayList<>();
            } else {
                f.append(c);
            }
        }
        if (f.length() > 0 || !cur.isEmpty()) {
            cur.add(f.toString());
            rows.add(cur.toArray(new String[0]));
        }
        return rows;
    }
}

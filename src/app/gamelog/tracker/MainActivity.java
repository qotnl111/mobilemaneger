package app.gamelog.tracker;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.util.Xml;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

public class MainActivity extends Activity {

    static final int[] MIN_OPTIONS = {1, 2, 3, 5, 10, 15, 30};
    static final long DAY_MS = 24L * 60L * 60L * 1000L;
    static final int DAYS = 7;
    static final int[] RESET_HOURS = {0, 4, 5, 6};
    static final String RAW = "https://raw.githubusercontent.com/qotnl111/mobilemaneger/main/";

    static final int BG = 0xFF12141A;
    static final int CARD = 0xFF1D2029;
    static final int LINE = 0xFF2C303C;
    static final int TEXT = 0xFFF2F3F7;
    static final int SUB = 0xFF9AA0AE;
    static final int TODO = 0xFFFFB547;
    static final int DONE = 0xFF4ADE80;

    SharedPreferences prefs;
    UsageStatsManager usm;
    PackageManager pm;
    Handler ui = new Handler(Looper.getMainLooper());
    int generation = 0;

    LinearLayout strip;
    HorizontalScrollView cardScroll;
    LinearLayout compactList;
    TextView viewBtn, filterBtn, sortBtn;
    ProgressBar dailyProgress;
    LinearLayout detail;
    boolean editMode = false;
    final Set<String> picked = new HashSet<String>();
    TextView editBtn;
    TextView favBtn;
    TextView removeBtn;
    LinearLayout editBar;
    String selected;
    List<Item> lastItems = new ArrayList<Item>();
    final Map<String, List<String[]>> newsCache = new HashMap<String, List<String[]>>();
    final Map<String, Long> newsTime = new HashMap<String, Long>();
    LinearLayout permBox;
    TextView summary;

    static class Item {
        String pkg;
        String label;
        Drawable icon;
        long[] days = new long[DAYS];
        long week;
        long total;
        boolean played;
        boolean manual;
        long base = -1;     // play time when marked not done today; done again at base + threshold
        boolean fav;        // starred by the person
        long pc;            // today's play time reported by other devices (PC), already included in days[0]
        int streak;         // days done in a row, alive only if done today or yesterday
        int missed = -1;    // days in a row not done, counting today; -1 = no record
        int ownHour = -1;   // this game's own day start, -1 = follow the global setting
        int dayHour;        // day start actually used
        String dayKey = ""; // storage key of this game's current day
        int cap;            // stamina cap, 0 = not tracked
        double regen;       // minutes per point, 0 = no gradual refill
        int daily = -1;     // hour of a full daily refill, -1 = none
        long aTime;         // anchor: stamina was aVal at aTime
        int aVal;
        long autoAnchor;
        long upd;           // next game update day (local midnight), 0 = none
        int updCycle;       // repeat every N days, 0 = one-off
        boolean updTime;    // upd carries a time of day
        long updDur;        // length of the update window in ms, 0 = no end time
        boolean[] done = new boolean[DAYS];
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("gamelog", MODE_PRIVATE);
        usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        pm = getPackageManager();
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        setContentView(buildUi());
    }

    @Override
    protected void onPause() {
        super.onPause();
        GameWidget.updateAll(this);     // keep the home screen widget in step with the app
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        checkNewGames();
        syncNow(true);
    }

    // ---------- UI ----------

    int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    GradientDrawable box(int fill, int stroke, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(1.5f), stroke);
        return g;
    }

    TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    TextView button(String s, int fill, int textColor) {
        TextView t = text(s, 14, textColor, true);
        t.setBackground(box(fill, 0, 12));
        t.setPadding(dp(16), dp(11), dp(16), dp(11));
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        return t;
    }

    // ---------- favorites ----------

    Set<String> favs() {
        Set<String> f = prefs.getStringSet("favs", null);
        return f == null ? new HashSet<String>() : new HashSet<String>(f);
    }

    void toggleFav(String pkg) {
        Set<String> f = favs();
        if (!f.remove(pkg)) f.add(pkg);
        prefs.edit().putStringSet("favs", f).apply();
        refresh();
    }

    TextView starView(final Item it, int sp) {
        TextView t = text(it.fav ? "★" : "☆", sp, it.fav ? TODO : SUB, true);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                toggleFav(it.pkg);
            }
        });
        return t;
    }

    View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(20), dp(24), dp(20), dp(8));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(text("게임 관리", 26, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        editBtn = button("편집", CARD, TEXT);
        editBtn.setPadding(dp(16), dp(8), dp(16), dp(8));
        editBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                editMode = !editMode;
                picked.clear();
                render(lastItems);
            }
        });
        favBtn = button("☆", CARD, SUB);
        favBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
        favBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                prefs.edit().putBoolean("favOnly", !prefs.getBoolean("favOnly", false)).apply();
                render(lastItems);
            }
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.setMargins(0, 0, dp(8), 0);
        titleRow.addView(favBtn, flp);
        titleRow.addView(editBtn);
        head.addView(titleRow);
        summary = text("", 14, SUB, false);
        summary.setPadding(0, dp(4), 0, 0);
        head.addView(summary);
        dailyProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        dailyProgress.setProgressTintList(ColorStateList.valueOf(DONE));
        dailyProgress.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
        head.addView(dailyProgress, new LinearLayout.LayoutParams(-1, dp(6)));
        LinearLayout controls = new LinearLayout(this);
        viewBtn = button("보기", CARD, TEXT);
        filterBtn = button("전체", CARD, TEXT);
        sortBtn = button("기본순", CARD, TEXT);
        controls.addView(viewBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        controls.addView(filterBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        controls.addView(sortBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(controls);
        viewBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { chooseUi("viewMode", "보기 방식", new String[]{"가로 카드", "목록", "2열 그리드"}); }
        });
        filterBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { chooseUi("statusFilter", "완료 상태", new String[]{"전체", "미완료", "완료"}); }
        });
        sortBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { chooseUi("uiSort", "정렬", new String[]{"기본순", "충전 임박순", "연속 플레이순"}); }
        });
        root.addView(head);

        // permission box
        permBox = new LinearLayout(this);
        permBox.setOrientation(LinearLayout.VERTICAL);
        permBox.setBackground(box(CARD, TODO, 16));
        permBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        permBox.addView(text("플레이 시간을 읽으려면 권한이 필요해요", 15, TEXT, true));
        TextView why = text("설정에서 '게임 관리'의 사용 기록 접근을 허용해 주세요.", 13, SUB, false);
        why.setPadding(0, dp(4), 0, dp(12));
        permBox.addView(why);
        TextView grant = button("사용 기록 접근 허용하기", TODO, 0xFF1A1300);
        grant.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "설정 > 앱 > 특별한 접근 > 사용 기록 접근에서 허용해 주세요",
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        permBox.addView(grant);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.setMargins(dp(20), dp(8), dp(20), dp(8));
        root.addView(permBox, plp);

        // slide bar
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        cardScroll = scroll;
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(20), dp(12), dp(8), dp(12));
        strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        scroll.addView(strip, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // edit mode bar: remove every picked game at once
        editBar = new LinearLayout(this);
        editBar.setOrientation(LinearLayout.VERTICAL);
        editBar.setPadding(dp(20), 0, dp(20), dp(12));
        removeBtn = button("", LINE, SUB);
        removeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (picked.isEmpty()) return;
                Set<String> t = tracked();
                for (String gone : picked) StaminaReceiver.cancel(MainActivity.this, gone);
                t.removeAll(picked);
                saveTracked(t);
                Toast.makeText(MainActivity.this, picked.size() + "개를 목록에서 뺐어요. 기록은 남아 있어요.",
                        Toast.LENGTH_SHORT).show();
                picked.clear();
                refresh();
            }
        });
        editBar.addView(removeBtn);
        editBar.setVisibility(View.GONE);
        root.addView(editBar);

        ScrollView ds = new ScrollView(this);
        ds.setVerticalScrollBarEnabled(false);
        detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setPadding(dp(20), dp(4), dp(20), dp(16));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        compactList = new LinearLayout(this);
        compactList.setOrientation(LinearLayout.VERTICAL);
        compactList.setPadding(dp(20), dp(4), dp(20), dp(8));
        body.addView(compactList);
        body.addView(detail);
        ds.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(ds, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // buttons
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(20), dp(10), dp(20), dp(16));
        TextView add = button("+ 게임 추가", TODO, 0xFF1A1300);
        add.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showAddDialog();
            }
        });
        row.addView(add);
        TextView set = button("설정", CARD, TEXT);
        set.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showSettings();
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.setMargins(dp(10), 0, 0, 0);
        row.addView(set, rlp);
        TextView stats = button("통계", CARD, TEXT);
        stats.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showStats();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(dp(10), 0, 0, 0);
        row.addView(stats, slp);
        root.addView(row);

        return root;
    }

    View card(final Item it) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        final boolean sel = it.pkg.equals(selected);
        if (editMode) {
            boolean pk = picked.contains(it.pkg);
            c.setBackground(box(pk ? 0xFF3A1F24 : CARD, pk ? 0xFFFF6B6B : LINE, 18));
        } else {
            c.setBackground(box(sel ? 0xFF282C39 : CARD, sel ? TEXT : (it.played ? DONE : TODO), 18));
        }

        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        ImageView icon = new ImageView(this);
        if (it.icon != null) icon.setImageDrawable(it.icon);
        if (it.played) icon.setAlpha(0.55f);
        iconRow.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        iconRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        if (!editMode) iconRow.addView(starView(it, 24), new LinearLayout.LayoutParams(dp(44), dp(44)));
        c.addView(iconRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView name = text(it.label, 15, TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0, dp(10), 0, dp(6));
        c.addView(name);

        TextView pill = text(it.played ? (it.days[0] < minMs() ? "✓ 완료 (직접)" : "✓ 플레이 완료") : "아직 안 함", 12,
                it.played ? DONE : 0xFF1A1300, true);
        pill.setBackground(box(it.played ? 0x224ADE80 : TODO, 0, 20));
        pill.setPadding(dp(9), dp(3), dp(9), dp(3));
        c.addView(pill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        String badge = streakText(it);
        if (badge != null) {
            TextView bt = text(badge, 11, it.missed >= 2 ? 0xFFFF6B6B : DONE, true);
            bt.setPadding(0, dp(6), 0, 0);
            c.addView(bt);
        }

        if (it.cap > 0) {
            int sv = stamNow(it);
            boolean full = sv >= it.cap;
            TextView s1 = text("⚡ " + (sv < 0 ? "?" : String.valueOf(sv)) + " / " + it.cap, 13,
                    full ? TODO : TEXT, true);
            s1.setPadding(0, dp(8), 0, 0);
            c.addView(s1);
            String when = sv < 0 ? "기록 대기 중" : (full ? "가득 찼어요" : fmt(fullAt(it) - System.currentTimeMillis()) + " 뒤 가득");
            c.addView(text(when, 11, full ? TODO : SUB, false));
        }

        if (it.upd > 0 && daysUntil(it.upd) >= 0) {
            long du = daysUntil(it.upd);
            TextView ut = text(updText(it.upd, it.updTime, it.updDur), 11, du >= 0 && du <= 1 ? TODO : SUB, du >= 0 && du <= 1);
            ut.setPadding(0, dp(6), 0, 0);
            c.addView(ut);
        }

        TextView lab = text("오늘", 11, SUB, false);
        lab.setPadding(0, dp(12), 0, 0);
        c.addView(lab);
        c.addView(text(fmt(it.days[0]), 22, TEXT, true));

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax((int) (minMs() / 1000L));
        bar.setProgress((int) Math.min(minMs() / 1000L, (it.days[0] - Math.max(0L, it.base)) / 1000L));
        bar.setProgressTintList(ColorStateList.valueOf(it.played ? DONE : TODO));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        blp.setMargins(0, dp(6), 0, dp(12));
        c.addView(bar, blp);

        // last 7 days, oldest on the left, today on the right
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = DAYS - 1; i >= 0; i--) {
            View d = new View(this);
            boolean ok = it.done[i];
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(ok ? DONE : LINE);
            d.setBackground(g);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(10), dp(10));
            dlp.setMargins(0, 0, dp(6), 0);
            dots.addView(d, dlp);
        }
        c.addView(dots);

        TextView w = text("7일  " + fmt(it.week), 12, SUB, false);
        w.setPadding(0, dp(8), 0, 0);
        c.addView(w);
        c.addView(text("누적  " + fmt(it.total), 12, SUB, false));

        TextView run = button("▶ 실행", TODO, 0xFF1A1300);
        run.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        run.setPadding(dp(8), dp(9), dp(8), dp(9));
        run.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                launch(it);
            }
        });
        LinearLayout.LayoutParams runlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        runlp.setMargins(0, dp(12), 0, 0);
        c.addView(run, runlp);
        if (editMode) run.setVisibility(View.GONE);

        TextView mark = button(it.played ? "미완료 처리" : "완료 처리",
                it.played ? LINE : 0x224ADE80, it.played ? SUB : DONE);
        mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mark.setPadding(dp(8), dp(9), dp(8), dp(9));
        mark.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                toggleCompletion(it);
            }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(0, dp(8), 0, 0);
        c.addView(mark, mlp);
        if (editMode) mark.setVisibility(View.GONE);

        c.setClickable(true);
        c.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (editMode) {
                    if (!picked.remove(it.pkg)) picked.add(it.pkg);
                } else {
                    selected = it.pkg;
                    prefs.edit().putString("sel", it.pkg).apply();
                }
                render(lastItems);
            }
        });
        c.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                if (editMode) return true;
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(it.label)
                        .setMessage("목록에서 뺄까요? 기록은 지워지지 않아요.")
                        .setPositiveButton("빼기", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                Set<String> s = tracked();
                                s.remove(it.pkg);
                                saveTracked(s);
                                refresh();
                            }
                        })
                        .setNegativeButton("취소", null)
                        .show();
                return true;
            }
        });
        return c;
    }

    void render(List<Item> all) {
        lastItems = all;
        boolean favOnly = prefs.getBoolean("favOnly", false);
        List<Item> items = new ArrayList<Item>(all);
        if (favOnly) {
            items = new ArrayList<Item>();
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).fav) items.add(all.get(i));
            }
        }
        int mode = prefs.getInt("viewMode", 0);
        int filter = editMode ? 0 : prefs.getInt("statusFilter", 0);
        final int sort = prefs.getInt("uiSort", 0);
        viewBtn.setText(new String[]{"가로 카드","목록","2열 그리드"}[mode]);
        filterBtn.setText(new String[]{"전체","미완료","완료"}[filter]);
        sortBtn.setText(new String[]{"기본순","충전 임박순","연속 플레이순"}[sort]);
        for (int i = items.size()-1; i >= 0; i--) {
            if ((filter == 1 && items.get(i).played) || (filter == 2 && !items.get(i).played)) items.remove(i);
        }
        if (sort != 0) {
            final long now = System.currentTimeMillis();
            Collections.sort(items, new Comparator<Item>() {
                public int compare(Item a, Item b) {
                    if (a.played != b.played) return a.played ? 1 : -1;
                    if (sort == 2) return Integer.compare(b.streak, a.streak);
                    return Long.compare(untilFull(a, now), untilFull(b, now));
                }
            });
        }
        favBtn.setText(favOnly ? "★" : "☆");
        favBtn.setTextColor(favOnly ? 0xFF1A1300 : SUB);
        favBtn.setBackground(box(favOnly ? TODO : CARD, 0, 12));
        if (selected == null) selected = prefs.getString("sel", null);
        Item selItem = null;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).pkg.equals(selected)) selItem = items.get(i);
        }
        if (selItem == null && !items.isEmpty()) {
            selItem = items.get(0);
            selected = selItem.pkg;
        }
        showDetail(selItem);
        armNotifications(all);
        Set<String> present = new HashSet<String>();
        for (int i = 0; i < all.size(); i++) present.add(all.get(i).pkg);
        picked.retainAll(present);
        editBtn.setText(editMode ? "완료" : "편집");
        editBtn.setBackground(box(editMode ? TODO : CARD, 0, 12));
        editBtn.setTextColor(editMode ? 0xFF1A1300 : TEXT);
        editBar.setVisibility(editMode ? View.VISIBLE : View.GONE);
        if (picked.isEmpty()) {
            removeBtn.setText("뺄 게임을 눌러서 선택하세요");
            removeBtn.setBackground(box(LINE, 0, 12));
            removeBtn.setTextColor(SUB);
        } else {
            removeBtn.setText("선택한 " + picked.size() + "개 목록에서 제거");
            removeBtn.setBackground(box(0xFFFF6B6B, 0, 12));
            removeBtn.setTextColor(0xFF2A0508);
        }
        strip.removeAllViews();
        compactList.removeAllViews();
        cardScroll.setVisibility(mode == 0 ? View.VISIBLE : View.GONE);
        compactList.setVisibility(mode == 0 ? View.GONE : View.VISIBLE);
        int done = 0;
        for (Item it : all) if (it.played) done++;
        dailyProgress.setMax(Math.max(1, all.size()));
        dailyProgress.setProgress(done);
        summary.setText("오늘 " + done + " / " + all.size() + " 완료 · " + (all.isEmpty() ? 0 : done * 100 / all.size()) + "% · 자동 " + minMin() + "분");
        if (items.isEmpty()) {
            TextView empty = text("표시할 게임이 없어요", 14, SUB, false);
            empty.setPadding(dp(12), dp(16), dp(12), dp(16));
            (mode == 0 ? strip : compactList).addView(empty);
        }
        LinearLayout gridRow = null;
        for (int i = 0; i < items.size(); i++) {
            if (mode == 0) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(158), -2);
                lp.setMargins(0, 0, dp(12), 0);
                strip.addView(card(items.get(i)), lp);
            } else if (mode == 1) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = dp(8);
                compactList.addView(compactCard(items.get(i)), lp);
            } else {
                if (i % 2 == 0) {
                    gridRow = new LinearLayout(this);
                    compactList.addView(gridRow);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                lp.setMargins(dp(3), 0, dp(3), dp(8));
                gridRow.addView(compactCard(items.get(i)), lp);
                if (i == items.size()-1 && i % 2 == 0) gridRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
            }
        }
    }

    void chooseUi(final String key, String title, final String[] options) {
        new AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(options, prefs.getInt(key, 0), new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    prefs.edit().putInt(key, which).apply();
                    d.dismiss();
                    render(lastItems);
                }
            }).setNegativeButton("취소", null).show();
    }

    void toggleCompletion(Item it) {
                String mk = "m:" + it.dayKey + ":" + it.pkg;
                String xk = "x:" + it.dayKey + ":" + it.pkg;
                boolean auto = it.days[0] >= minMs();
                SharedPreferences.Editor e = prefs.edit();
                if (it.played) {
                    // back to not done; forget today's "stamina spent" assumption
                    e.remove(mk).remove("aa:" + it.pkg);
                    if (it.manual) e.remove("at:" + it.pkg).remove("av:" + it.pkg);
                    if (auto) e.putLong(xk, it.days[0]);   // done again after another full threshold of play
                } else {
                    e.remove(xk);
                    if (!auto) {
                        e.putBoolean(mk, true)
                                .putLong("at:" + it.pkg, System.currentTimeMillis())
                                .putInt("av:" + it.pkg, 0);
                    }
                }
                e.apply();
                refresh();
    }

    View compactCard(final Item it) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(10), dp(10), dp(10), dp(10));
        c.setBackground(box(CARD, editMode && picked.contains(it.pkg) ? 0xFFFF6B6B : it.pkg.equals(selected) ? TEXT : it.played ? DONE : LINE, 12));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(it.icon);
        top.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView name = text(it.label, 14, TEXT, true);
        name.setPadding(dp(8),0,0,0);
        top.addView(name, new LinearLayout.LayoutParams(0,-2,1f));
        if (!editMode) top.addView(starView(it,20), new LinearLayout.LayoutParams(dp(36),dp(40)));
        c.addView(top);
        c.addView(text((it.played ? "✓ 완료" : "미완료") + " · " + fmt(it.days[0]), 12, it.played ? DONE : TODO, true));
        int v = stamNow(it);
        if (it.cap > 0) {
            c.addView(text("⚡ " + (v < 0 ? "?" : String.valueOf(v)) + " / " + it.cap + (v >= it.cap ? " · 가득" : v < 0 ? "" : " · " + fmt(untilFull(it,System.currentTimeMillis()))), 12, v >= it.cap ? TODO : SUB, false));
            if (v >= 0) {
                ProgressBar p = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                p.setMax(it.cap); p.setProgress(v);
                p.setProgressTintList(ColorStateList.valueOf(TODO));
                c.addView(p,new LinearLayout.LayoutParams(-1,dp(5)));
            }
        }
        if (!editMode) {
            TextView run = button("▶ 실행", TODO, 0xFF1A1300);
            run.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { launch(it); } });
            c.addView(run);
            TextView mark = button(it.played ? "미완료 처리" : "완료 처리", LINE, it.played ? SUB : DONE);
            mark.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { toggleCompletion(it); }
            });
            c.addView(mark);
        }
        c.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (editMode) { if (!picked.remove(it.pkg)) picked.add(it.pkg); }
                else { selected = it.pkg; prefs.edit().putString("sel",it.pkg).apply(); }
                render(lastItems);
                if (!editMode) detail.requestRectangleOnScreen(new android.graphics.Rect(0,0,detail.getWidth(),dp(100)));
            }
        });
        return c;
    }

    // ---------- detail panel ----------

    void launch(Item it) {
        try {
            Intent li = pm.getLaunchIntentForPackage(it.pkg);
            if (li != null) {
                startActivity(li);
                return;
            }
        } catch (Exception e) {
            // fall through to the message
        }
        Toast.makeText(this, "이 게임을 실행할 수 없어요", Toast.LENGTH_SHORT).show();
    }

    void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "링크를 열 수 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    static String enc(String q) {
        try {
            return URLEncoder.encode(q, "UTF-8");
        } catch (Exception e) {
            return q;
        }
    }

    static String shortFmt(long ms) {
        long min = ms / 60000L;
        if (min < 1) return ms > 0 ? "1분↓" : "";
        if (min < 60) return min + "분";
        return (min / 60L) + "시간";
    }

    String dayName(int back, int hour) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(dayStart(back, null, hour));
        return String.valueOf("일월화수목금토".charAt(c.get(Calendar.DAY_OF_WEEK) - 1));
    }

    LinearLayout linkRow(TextView a, TextView b) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        la.setMargins(0, 0, dp(8), dp(8));
        LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lb.setMargins(0, 0, 0, dp(8));
        r.addView(a, la);
        r.addView(b, lb);
        return r;
    }

    void showDetail(final Item it) {
        detail.removeAllViews();
        if (it == null) {
            detail.addView(text("게임을 추가하면 여기에 기록과 뉴스가 나와요", 13, SUB, false));
            return;
        }

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(it.label, 19, TEXT, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(starView(it, 24), new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView run = button("▶ 실행", TODO, 0xFF1A1300);
        run.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                launch(it);
            }
        });
        top.addView(run);
        detail.addView(top);

        String sbadge = streakText(it);
        TextView st = text("오늘 " + fmt(it.days[0]) + (it.pc > 0 ? " (PC " + fmt(it.pc) + ")" : "") + " · 7일 " + fmt(it.week) + " · 누적 " + fmt(it.total)
                + (sbadge != null ? "\n" + sbadge : ""), 13, SUB, false);
        st.setLineSpacing(dp(3), 1f);
        st.setPadding(0, dp(6), 0, dp(12));
        detail.addView(st);

        // 7-day chart, oldest on the left
        LinearLayout chart = new LinearLayout(this);
        chart.setOrientation(LinearLayout.HORIZONTAL);
        chart.setBackground(box(CARD, 0, 16));
        chart.setPadding(dp(8), dp(12), dp(8), dp(12));
        long max = minMs();
        for (int i = 0; i < DAYS; i++) max = Math.max(max, it.days[i]);
        for (int i = DAYS - 1; i >= 0; i--) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView val = text(shortFmt(it.days[i]), 10, SUB, false);
            val.setGravity(Gravity.CENTER);
            col.addView(val);
            LinearLayout holder = new LinearLayout(this);
            holder.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            View bar = new View(this);
            bar.setBackground(box(it.done[i] ? DONE : (it.days[i] > 0 ? TODO : LINE), 0, 4));
            int h = Math.max(dp(3), (int) (dp(52) * ((double) it.days[i] / (double) max)));
            holder.addView(bar, new LinearLayout.LayoutParams(dp(16), h));
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
            hlp.setMargins(0, dp(2), 0, dp(4));
            col.addView(holder, hlp);
            TextView dl = text(i == 0 ? "오늘" : dayName(i, it.dayHour), 11, i == 0 ? TEXT : SUB, i == 0);
            dl.setGravity(Gravity.CENTER);
            col.addView(dl);
            chart.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        detail.addView(chart);

        TextView dayBtn = button("이 게임의 하루 시작: "
                + (it.ownHour >= 0 ? hourName(it.ownHour) : "기본 (" + hourName(resetHour()) + ")"),
                CARD, it.ownHour >= 0 ? TODO : SUB);
        dayBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dayBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showGameDayDialog(it);
            }
        });
        LinearLayout.LayoutParams dblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dblp.setMargins(0, dp(8), 0, 0);
        detail.addView(dayBtn, dblp);

        TextView sh = text("스테미나", 15, TEXT, true);
        sh.setPadding(0, dp(18), 0, dp(8));
        detail.addView(sh);
        if (it.cap <= 0) {
            TextView setup = button("+ 스테미나 설정 (상한 · 회복 속도)", CARD, SUB);
            setup.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    editStamina(it);
                }
            });
            detail.addView(setup);
        } else {
            int sv = stamNow(it);
            String msg;
            if (sv < 0) {
                msg = "아직 기준 기록이 없어요.\n플레이를 완료하거나 현재 값을 입력하면 계산을 시작해요.";
            } else if (sv >= it.cap) {
                msg = "가득 찼어요  " + it.cap + " / " + it.cap;
            } else {
                long fa = fullAt(it);
                msg = "현재 약 " + sv + " / " + it.cap + "\n"
                        + new SimpleDateFormat("M월 d일 a h:mm", Locale.KOREA).format(new Date(fa))
                        + "에 가득 (" + fmt(fa - System.currentTimeMillis()) + " 뒤)";
            }
            TextView sb = text(msg, 14, sv >= it.cap ? TODO : TEXT, false);
            sb.setLineSpacing(dp(4), 1f);
            sb.setBackground(box(CARD, 0, 14));
            sb.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sblp.setMargins(0, 0, 0, dp(8));
            detail.addView(sb, sblp);
            TextView setNow = button("현재 값 입력", CARD, TEXT);
            setNow.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    editStaminaNow(it);
                }
            });
            TextView conf = button("상한 · 속도 설정", CARD, TEXT);
            conf.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    editStamina(it);
                }
            });
            detail.addView(linkRow(setNow, conf));
        }

        // game update day
        TextView uh = text("업데이트 날짜", 15, TEXT, true);
        uh.setPadding(0, dp(10), 0, dp(8));
        detail.addView(uh);
        if (it.upd > 0) {
            long du = daysUntil(it.upd);
            String um = new SimpleDateFormat(it.updTime ? "M월 d일 (E) a h:mm" : "M월 d일 (E)", Locale.KOREA)
                    .format(new Date(it.upd))
                    + endText(it)
                    + " · " + updText(it.upd, it.updTime, it.updDur).replace("업데이트 ", "");
            if (it.updCycle > 0) um += "\n" + it.updCycle + "일마다 반복";
            TextView ub = text(um, 14, du >= 0 && du <= 1 ? TODO : TEXT, false);
            ub.setLineSpacing(dp(4), 1f);
            ub.setBackground(box(CARD, 0, 14));
            ub.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams ublp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ublp.setMargins(0, 0, 0, dp(8));
            detail.addView(ub, ublp);
        }
        TextView pick = button(it.upd > 0 ? "날짜 변경" : "+ 날짜 등록", CARD, it.upd > 0 ? TEXT : SUB);
        pick.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pickUpdateDate(it);
            }
        });
        TextView cyc = button(it.upd > 0 ? "반복 · 지우기" : "반복 주기", CARD, it.upd > 0 ? TEXT : SUB);
        cyc.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                editUpdateCycle(it);
            }
        });
        detail.addView(linkRow(pick, cyc));

        // quick links
        TextView lh = text("바로가기", 15, TEXT, true);
        lh.setPadding(0, dp(18), 0, dp(8));
        detail.addView(lh);
        TextView store = button("스토어 페이지", CARD, TEXT);
        store.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + it.pkg)));
                } catch (Exception e) {
                    openUrl("https://play.google.com/store/apps/details?id=" + it.pkg);
                }
            }
        });
        TextView site = button("공식 사이트 찾기", CARD, TEXT);
        site.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openUrl("https://www.google.com/search?q=" + enc(it.label + " 공식 사이트"));
            }
        });
        TextView tube = button("유튜브 영상", CARD, TEXT);
        tube.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openUrl("https://www.youtube.com/results?search_query=" + enc(it.label));
            }
        });
        final String mine = prefs.getString("u:" + it.pkg, null);
        TextView my = button(mine == null ? "+ 내 링크 등록" : "내 링크 열기", CARD, mine == null ? SUB : TODO);
        my.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (mine == null) editLink(it);
                else openUrl(mine);
            }
        });
        my.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                editLink(it);
                return true;
            }
        });
        detail.addView(linkRow(store, site));
        detail.addView(linkRow(tube, my));
        if (mine != null) {
            detail.addView(text("내 링크는 길게 눌러 수정", 11, SUB, false));
        }

        // news
        TextView nh = text("최신 뉴스", 15, TEXT, true);
        nh.setPadding(0, dp(14), 0, dp(8));
        detail.addView(nh);
        LinearLayout newsBox = new LinearLayout(this);
        newsBox.setOrientation(LinearLayout.VERTICAL);
        detail.addView(newsBox);
        loadNews(it, newsBox);
    }

    /** First daily refill moment after the anchor, or 0 when the game has none. */
    static long nextDaily(Item it) {
        if (it.daily < 0) return 0L;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(it.aTime);
        c.set(Calendar.HOUR_OF_DAY, it.daily);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= it.aTime) c.add(Calendar.DAY_OF_YEAR, 1);
        return c.getTimeInMillis();
    }

    static int stamNow(Item it) {
        if (it.cap <= 0 || it.aTime <= 0 || (it.regen <= 0 && it.daily < 0)) return -1;
        long now = System.currentTimeMillis();
        long nd = nextDaily(it);
        if (nd > 0 && now >= nd) return it.cap;
        long v = it.aVal;
        if (it.regen > 0) v += Math.max(0L, (long) ((now - it.aTime) / (it.regen * 60000.0)));
        return (int) Math.max(0L, Math.min((long) it.cap, v));
    }

    static long fullAt(Item it) {
        long best = Long.MAX_VALUE;
        if (it.regen > 0) {
            best = it.aTime + (long) (Math.max(0, it.cap - it.aVal) * it.regen * 60000.0);
        }
        long nd = nextDaily(it);
        if (nd > 0) best = Math.min(best, nd);
        return best;
    }

    /** Time left until stamina is full; games without stamina data sort last. */
    static long untilFull(Item it, long now) {
        int v = stamNow(it);
        if (v < 0) return Long.MAX_VALUE;
        if (v >= it.cap) return 0L;
        return Math.max(0L, fullAt(it) - now);
    }

    static double fill(Item it) {
        int v = stamNow(it);
        return v < 0 ? -1.0 : (double) v / (double) it.cap;
    }

    EditText numberField(String hint, String value, boolean decimal) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        e.setHint(hint);
        e.setText(value);
        return e;
    }

    void editStamina(final Item it) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        final EditText capIn = numberField("상한 (예: 240)", it.cap > 0 ? String.valueOf(it.cap) : "", false);
        String rv = "";
        if (it.regen > 0) {
            rv = it.regen == Math.floor(it.regen) ? String.valueOf((long) it.regen) : String.valueOf(it.regen);
        }
        final EditText regIn = numberField("1 회복에 걸리는 분 (예: 6)", rv, true);
        box.addView(text("상한", 12, SUB, false));
        box.addView(capIn);
        final EditText dayIn = numberField("0 ~ 23 (예: 4)", it.daily >= 0 ? String.valueOf(it.daily) : "", false);
        box.addView(text("1 회복에 걸리는 시간(분) · 조금씩 안 차면 비우기", 12, SUB, false));
        box.addView(regIn);
        box.addView(text("매일 통째로 회복되는 시각(시) · 없으면 비우기", 12, SUB, false));
        box.addView(dayIn);
        new AlertDialog.Builder(this)
                .setTitle(it.label + " 스테미나")
                .setMessage("플레이 완료 시점에 다 쓴 것으로 보고 계산해요. 조금씩 차는 게임은 회복 시간을, 하루 한 번 통째로 차는 게임은 회복 시각을 넣으세요. 둘 다 넣어도 돼요. 상한을 비우면 표시를 꺼요.")
                .setView(box)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        int cap = 0;
                        float reg = 0f;
                        try {
                            cap = Integer.parseInt(capIn.getText().toString().trim());
                        } catch (Exception e) {
                            cap = 0;
                        }
                        try {
                            reg = Float.parseFloat(regIn.getText().toString().trim());
                        } catch (Exception e) {
                            reg = 0f;
                        }
                        int day = -1;
                        try {
                            day = Integer.parseInt(dayIn.getText().toString().trim());
                        } catch (Exception e) {
                            day = -1;
                        }
                        if (day > 23) day = -1;
                        if (reg < 0f) reg = 0f;
                        if (cap <= 0) {
                            prefs.edit().remove("sc:" + it.pkg).remove("sr:" + it.pkg)
                                    .remove("sd:" + it.pkg).apply();
                        } else if (reg <= 0f && day < 0) {
                            Toast.makeText(MainActivity.this, "회복 시간이나 매일 회복 시각 중 하나는 넣어 주세요",
                                    Toast.LENGTH_LONG).show();
                            return;
                        } else {
                            prefs.edit().putInt("sc:" + it.pkg, cap).putFloat("sr:" + it.pkg, reg)
                                    .putInt("sd:" + it.pkg, day).apply();
                        }
                        refresh();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    void editStaminaNow(final Item it) {
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        final EditText in = numberField("0 ~ " + it.cap, "", false);
        box.addView(in, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("지금 스테미나")
                .setMessage("게임에 보이는 현재 값을 넣으면 여기서부터 다시 계산해요.")
                .setView(box)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        int v;
                        try {
                            v = Integer.parseInt(in.getText().toString().trim());
                        } catch (Exception e) {
                            return;
                        }
                        v = Math.max(0, Math.min(it.cap, v));
                        prefs.edit().putLong("at:" + it.pkg, System.currentTimeMillis())
                                .putInt("av:" + it.pkg, v).apply();
                        refresh();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    static long todayMidnight() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static long daysUntil(long when) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(when);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return Math.round((c.getTimeInMillis() - todayMidnight()) / (double) DAY_MS);
    }

    static String endText(Item it) {
        if (!it.updTime || it.updDur <= 0) return "";
        long end = it.upd + it.updDur;
        boolean sameDay = daysUntil(end) == daysUntil(it.upd);
        return " ~ " + (sameDay ? "" : "다음날 ")
                + new SimpleDateFormat("a h:mm", Locale.KOREA).format(new Date(end));
    }

    static String updText(long upd, boolean hasTime, long dur) {
        long du = daysUntil(upd);
        long now = System.currentTimeMillis();
        if (hasTime) {
            if (dur > 0 && now >= upd && now < upd + dur) {
                return "업데이트 중 · " + fmt(upd + dur - now) + " 뒤 끝";
            }
            if (now < upd && upd - now < DAY_MS) return "업데이트 " + fmt(upd - now) + " 뒤";
            if (now >= upd && du == 0) return "업데이트 오늘 완료";
        }
        if (du == 0) return "업데이트 오늘!";
        if (du > 0) return "업데이트 D-" + du;
        return "업데이트 " + (-du) + "일 지남";
    }

    void pickUpdateDate(final Item it) {
        final Calendar c = Calendar.getInstance();
        if (it.upd > 0) c.setTimeInMillis(it.upd);
        final int oldH = it.updTime ? c.get(Calendar.HOUR_OF_DAY) : 12;
        final int oldM = it.updTime ? c.get(Calendar.MINUTE) : 0;
        int eh0 = -1, em0 = 0;
        if (it.updTime && it.updDur > 0) {
            Calendar ec = Calendar.getInstance();
            ec.setTimeInMillis(it.upd + it.updDur);
            eh0 = ec.get(Calendar.HOUR_OF_DAY);
            em0 = ec.get(Calendar.MINUTE);
        }
        final int endH = eh0, endM = em0;
        new DatePickerDialog(this, new DatePickerDialog.OnDateSetListener() {
            public void onDateSet(DatePicker view, final int y, final int m, final int d) {
                Calendar n = Calendar.getInstance();
                n.clear();
                n.set(y, m, d, 0, 0, 0);
                prefs.edit().putLong("ud:" + it.pkg, n.getTimeInMillis())
                        .putBoolean("ut:" + it.pkg, false).remove("ul:" + it.pkg).apply();
                refresh();
                TimePickerDialog tp = new TimePickerDialog(MainActivity.this,
                        new TimePickerDialog.OnTimeSetListener() {
                            public void onTimeSet(TimePicker tv, int h, int min) {
                                final Calendar t = Calendar.getInstance();
                                t.clear();
                                t.set(y, m, d, h, min, 0);
                                prefs.edit().putLong("ud:" + it.pkg, t.getTimeInMillis())
                                        .putBoolean("ut:" + it.pkg, true)
                                        .remove("ul:" + it.pkg).apply();
                                refresh();
                                TimePickerDialog ep = new TimePickerDialog(MainActivity.this,
                                        new TimePickerDialog.OnTimeSetListener() {
                                            public void onTimeSet(TimePicker ev, int eh, int emin) {
                                                Calendar e = Calendar.getInstance();
                                                e.clear();
                                                e.set(y, m, d, eh, emin, 0);
                                                if (e.getTimeInMillis() <= t.getTimeInMillis()) {
                                                    e.add(Calendar.DAY_OF_YEAR, 1);   // ends after midnight
                                                }
                                                prefs.edit().putLong("ul:" + it.pkg,
                                                        e.getTimeInMillis() - t.getTimeInMillis()).apply();
                                                refresh();
                                            }
                                        }, endH >= 0 ? endH : (h + 1) % 24, endH >= 0 ? endM : min, false);
                                ep.setTitle("끝나는 시간 (취소하면 시작 시간만 저장)");
                                ep.show();
                            }
                        }, oldH, oldM, false);
                tp.setTitle("시작 시간 (취소하면 날짜만 저장)");
                tp.show();
            }
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }

    void editUpdateCycle(final Item it) {
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        final EditText in = numberField("예: 42 (6주)", it.updCycle > 0 ? String.valueOf(it.updCycle) : "", false);
        box.addView(in, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(it.label + " 업데이트 반복")
                .setMessage("며칠마다 업데이트되는지 넣으면 날짜가 지났을 때 다음 날짜로 자동으로 넘어가요. 비우면 반복하지 않아요.")
                .setView(box)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        int n = 0;
                        try {
                            n = Integer.parseInt(in.getText().toString().trim());
                        } catch (Exception e) {
                            n = 0;
                        }
                        if (n > 0) prefs.edit().putInt("uc:" + it.pkg, n).apply();
                        else prefs.edit().remove("uc:" + it.pkg).apply();
                        refresh();
                    }
                })
                .setNegativeButton("취소", null);
        if (it.upd > 0) {
            b.setNeutralButton("날짜 지우기", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    prefs.edit().remove("ud:" + it.pkg).remove("ut:" + it.pkg).remove("ul:" + it.pkg).apply();
                    refresh();
                }
            });
        }
        b.show();
    }

    /** True while a "not done" mark still holds: until another full threshold has been played. */
    static boolean blocked(Object mark, long played, long min) {
        if (mark instanceof Long) return played < ((Long) mark).longValue() + min;
        return Boolean.TRUE.equals(mark);
    }

    static String streakText(Item it) {
        if (it.missed >= 2) return it.missed + "일째 안 함";
        if (it.streak >= 2) return it.streak + "일 연속";
        return null;
    }

    static String hourName(int h) {
        if (h == 0) return "0시 (자정)";
        if (h < 12) return "오전 " + h + "시";
        if (h == 12) return "낮 12시";
        return "오후 " + (h - 12) + "시";
    }

    void showGameDayDialog(final Item it) {
        CharSequence[] names = new CharSequence[25];
        names[0] = "기본 설정 따름 (" + hourName(resetHour()) + ")";
        for (int h = 0; h < 24; h++) names[h + 1] = hourName(h);
        new AlertDialog.Builder(this)
                .setTitle(it.label + " 하루 시작")
                .setSingleChoiceItems(names, it.ownHour >= 0 ? it.ownHour + 1 : 0,
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) prefs.edit().remove("rh:" + it.pkg).apply();
                                else prefs.edit().putInt("rh:" + it.pkg, which - 1).apply();
                                d.dismiss();
                                refresh();
                            }
                        })
                .setNegativeButton("취소", null)
                .show();
    }

    void editLink(final Item it) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://");
        String cur = prefs.getString("u:" + it.pkg, "");
        input.setText(cur);
        new AlertDialog.Builder(this)
                .setTitle(it.label + " 내 링크")
                .setMessage("공식 카페, 쿠폰 입력 페이지처럼 자주 가는 주소를 넣어 두세요. 비우면 삭제돼요.")
                .setView(input)
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        String u = input.getText().toString().trim();
                        if (u.length() == 0) {
                            prefs.edit().remove("u:" + it.pkg).apply();
                        } else {
                            if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
                            prefs.edit().putString("u:" + it.pkg, u).apply();
                        }
                        render(lastItems);
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    void loadNews(final Item it, final LinearLayout newsBox) {
        Long at = newsTime.get(it.pkg);
        List<String[]> cached = newsCache.get(it.pkg);
        if (cached != null && at != null && System.currentTimeMillis() - at.longValue() < 30L * 60L * 1000L) {
            fillNews(newsBox, cached, it);
            return;
        }
        newsBox.addView(text("불러오는 중…", 13, SUB, false));
        final String pkg = it.pkg;
        final String label = it.label;
        new Thread(new Runnable() {
            public void run() {
                List<String[]> got = null;
                try {
                    got = fetchNews(label);
                } catch (Exception e) {
                    got = null;
                }
                final List<String[]> list = got;
                ui.post(new Runnable() {
                    public void run() {
                        if (list != null) {
                            newsCache.put(pkg, list);
                            newsTime.put(pkg, Long.valueOf(System.currentTimeMillis()));
                        }
                        if (isFinishing() || newsBox.getParent() == null || !pkg.equals(selected)) return;
                        fillNews(newsBox, list, it);
                    }
                });
            }
        }).start();
    }

    /** Headlines from the Google News search feed: {title, link, source, date}. */
    List<String[]> fetchNews(String label) throws Exception {
        HttpURLConnection c = open("https://news.google.com/rss/search?q=" + enc(label)
                + "&hl=ko&gl=KR&ceid=KR:ko");
        List<String[]> list = new ArrayList<String[]>();
        InputStream in = c.getInputStream();
        try {
            XmlPullParser xp = Xml.newPullParser();
            xp.setInput(in, null);
            String[] cur = null;
            String tag = null;
            int ev;
            while ((ev = xp.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    tag = xp.getName();
                    if ("item".equals(tag)) cur = new String[]{"", "", "", ""};
                } else if (ev == XmlPullParser.TEXT) {
                    if (cur != null && tag != null) {
                        String t = xp.getText();
                        if ("title".equals(tag)) cur[0] += t;
                        else if ("link".equals(tag)) cur[1] += t;
                        else if ("source".equals(tag)) cur[2] += t;
                        else if ("pubDate".equals(tag)) cur[3] += t;
                    }
                } else if (ev == XmlPullParser.END_TAG) {
                    if ("item".equals(xp.getName()) && cur != null) {
                        cur[0] = cur[0].trim();
                        cur[1] = cur[1].trim();
                        cur[2] = cur[2].trim();
                        String suffix = " - " + cur[2];
                        if (cur[2].length() > 0 && cur[0].endsWith(suffix)) {
                            cur[0] = cur[0].substring(0, cur[0].length() - suffix.length());
                        }
                        try {
                            Date d = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
                                    .parse(cur[3].trim());
                            cur[3] = new SimpleDateFormat("M월 d일", Locale.KOREA).format(d);
                        } catch (Exception e) {
                            cur[3] = "";
                        }
                        if (cur[0].length() > 0 && cur[1].length() > 0) list.add(cur);
                        cur = null;
                        if (list.size() >= 8) break;
                    }
                    tag = null;
                }
            }
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
                // already closed
            }
            c.disconnect();
        }
        return list;
    }

    void fillNews(LinearLayout newsBox, List<String[]> list, final Item it) {
        newsBox.removeAllViews();
        if (list == null) {
            newsBox.addView(text("뉴스를 불러오지 못했어요. 인터넷 연결을 확인해 주세요.", 13, SUB, false));
        } else if (list.isEmpty()) {
            newsBox.addView(text("관련 뉴스가 없어요", 13, SUB, false));
        } else {
            for (int i = 0; i < list.size(); i++) {
                final String[] n = list.get(i);
                LinearLayout b = new LinearLayout(this);
                b.setOrientation(LinearLayout.VERTICAL);
                b.setBackground(box(CARD, 0, 14));
                b.setPadding(dp(14), dp(12), dp(14), dp(12));
                TextView t = text(n[0], 14, TEXT, false);
                t.setMaxLines(2);
                t.setEllipsize(TextUtils.TruncateAt.END);
                b.addView(t);
                String meta = n[2];
                if (n[3].length() > 0) meta = meta.length() > 0 ? meta + " · " + n[3] : n[3];
                TextView m = text(meta, 12, SUB, false);
                m.setPadding(0, dp(4), 0, 0);
                b.addView(m);
                b.setClickable(true);
                b.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        openUrl(n[1]);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, 0, dp(8));
                newsBox.addView(b, lp);
            }
        }
        TextView more = button("뉴스 더 보기", CARD, SUB);
        more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openUrl("https://news.google.com/search?q=" + enc(it.label) + "&hl=ko&gl=KR&ceid=KR:ko");
            }
        });
        newsBox.addView(more);
    }

    // ---------- data ----------

    int minMin() {
        return prefs.getInt("minMin", 5);
    }

    long minMs() {
        return minMin() * 60L * 1000L;
    }

    int resetHour() {
        return prefs.getInt("resetHour", 4);
    }

    Set<String> tracked() {
        Set<String> s = prefs.getStringSet("pkgs", null);
        return s == null ? new HashSet<String>() : new HashSet<String>(s);
    }

    void saveTracked(Set<String> s) {
        prefs.edit().putStringSet("pkgs", new HashSet<String>(s)).apply();
    }

    boolean hasAccess() {
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isGame(ApplicationInfo ai) {
        return ai != null && (ai.category == ApplicationInfo.CATEGORY_GAME
                || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0);
    }

    List<ResolveInfo> launchables() {
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> l = null;
        try {
            l = pm.queryIntentActivities(q, 0);
        } catch (Exception e) {
            // fall through
        }
        return l == null ? new ArrayList<ResolveInfo>() : l;
    }

    /** First start: put every app the system marks as a game on the list. */
    void autoAddOnce() {
        if (prefs.getBoolean("init", false)) return;
        Set<String> s = tracked();
        List<ResolveInfo> l = launchables();
        for (int i = 0; i < l.size(); i++) {
            ResolveInfo r = l.get(i);
            if (r.activityInfo == null) continue;
            if (getPackageName().equals(r.activityInfo.packageName)) continue;
            if (isGame(r.activityInfo.applicationInfo)) s.add(r.activityInfo.packageName);
        }
        prefs.edit().putStringSet("pkgs", s).putBoolean("init", true).apply();
    }

    /**
     * Games installed after the last look. The first run only records what is installed
     * now, so games the person removed from the list are not brought back.
     */
    void checkNewGames() {
        List<ResolveInfo> l = launchables();
        Set<String> seen = prefs.getStringSet("seenPk", null);
        boolean first = seen == null;
        seen = first ? new HashSet<String>() : new HashSet<String>(seen);
        Set<String> have = tracked();
        final List<String> fresh = new ArrayList<String>();
        final List<String> names = new ArrayList<String>();
        for (int i = 0; i < l.size(); i++) {
            ResolveInfo r = l.get(i);
            if (r.activityInfo == null || !isGame(r.activityInfo.applicationInfo)) continue;
            String p = r.activityInfo.packageName;
            if (p == null || p.equals(getPackageName()) || seen.contains(p)) continue;
            seen.add(p);
            if (first || have.contains(p) || fresh.contains(p)) continue;
            fresh.add(p);
            String n;
            try {
                n = String.valueOf(r.loadLabel(pm));
            } catch (Exception e) {
                n = p;
            }
            names.add(n);
        }
        prefs.edit().putStringSet("seenPk", seen).apply();
        if (fresh.isEmpty()) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < names.size(); i++) sb.append(i > 0 ? ", " : "").append(names.get(i));
        if (prefs.getBoolean("autoNew", true)) {
            Set<String> t = tracked();
            t.addAll(fresh);
            saveTracked(t);
            refresh();
            Toast.makeText(this, "새 게임 추가: " + sb, Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("새 게임을 찾았어요")
                .setMessage(sb + "\n\n목록에 추가할까요?")
                .setPositiveButton("추가", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        Set<String> t = tracked();
                        t.addAll(fresh);
                        saveTracked(t);
                        refresh();
                    }
                })
                .setNegativeButton("안 할래요", null)
                .show();
    }

    /** Start of the play day that lies `back` days before today, plus its storage key. */
    long dayStart(int back, String[] keyOut) {
        return dayStart(back, keyOut, resetHour());
    }

    static long dayStart(int back, String[] keyOut, int h) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.HOUR_OF_DAY, -h);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_YEAR, -back);
        if (keyOut != null) {
            keyOut[0] = new SimpleDateFormat("yyyyMMdd", Locale.US).format(c.getTime());
        }
        c.add(Calendar.HOUR_OF_DAY, h);
        return c.getTimeInMillis();
    }

    /** Foreground time per tracked package between start and end. */
    static Map<String, Long> usage(UsageStatsManager usm, long start, long end, Set<String> pkgs,
            Map<String, Long> lastEnd) {
        Map<String, Long> total = new HashMap<String, Long>();
        if (end <= start) return total;
        UsageEvents ev = usm.queryEvents(start, end);
        if (ev == null) return total;
        Map<String, Long> open = new HashMap<String, Long>();   // "pkg/class" -> resume time
        Map<String, String> openPkg = new HashMap<String, String>();
        Set<String> seen = new HashSet<String>();
        UsageEvents.Event e = new UsageEvents.Event();
        List<String> closing = new ArrayList<String>();
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e);
            String pkg = e.getPackageName();
            int type = e.getEventType();
            long ts = e.getTimeStamp();

            // A game that was killed or crashed never reports "paused". It still stopped being
            // on screen when another app came to the front or the screen went off.
            boolean screenOff = type == 16 || type == 17 || type == 26;   // non-interactive, keyguard, shutdown
            if ((screenOff || (type == 1 && pkg != null)) && !open.isEmpty()) {
                closing.clear();
                for (Map.Entry<String, String> en : openPkg.entrySet()) {
                    if (screenOff || !en.getValue().equals(pkg)) closing.add(en.getKey());
                }
                for (int ci = 0; ci < closing.size(); ci++) {
                    String ck = closing.get(ci);
                    Long from = open.remove(ck);
                    String cp = openPkg.remove(ck);
                    if (from == null || cp == null) continue;
                    if (ts > from.longValue()) add(total, cp, ts - from.longValue());
                    Long le = lastEnd.get(cp);
                    if (le == null || le.longValue() < ts) lastEnd.put(cp, Long.valueOf(ts));
                }
            }

            if (pkg == null || !pkgs.contains(pkg)) continue;
            if (type != 1 && type != 2 && type != 23) continue;  // 1 = resumed, 2 = paused, 23 = stopped
            String key = pkg + "/" + e.getClassName();
            if (type == 1) {
                if (!open.containsKey(key)) {
                    open.put(key, Long.valueOf(ts));
                    openPkg.put(key, pkg);
                }
                seen.add(key);
            } else {
                Long s = open.remove(key);
                openPkg.remove(key);
                long from = -1;
                if (s != null) {
                    from = s.longValue();
                } else if (type == 2 && !seen.contains(key)) {
                    from = start;   // was already on screen when the day began
                }
                seen.add(key);
                if (from >= 0 && ts > from) {
                    add(total, pkg, ts - from);
                    Long le = lastEnd.get(pkg);
                    if (le == null || le.longValue() < ts) lastEnd.put(pkg, Long.valueOf(ts));
                }
            }
        }
        long stop = Math.min(end, System.currentTimeMillis());
        for (Map.Entry<String, Long> en : open.entrySet()) {
            long from = en.getValue().longValue();
            String pkg = openPkg.get(en.getKey());
            if (pkg != null && stop > from) add(total, pkg, stop - from);
            if (pkg != null) lastEnd.put(pkg, Long.valueOf(stop));
        }
        return total;
    }

    static void add(Map<String, Long> m, String k, long v) {
        Long cur = m.get(k);
        m.put(k, Long.valueOf((cur == null ? 0L : cur.longValue()) + v));
    }

    void refresh() {
        final int gen = ++generation;
        final boolean access = hasAccess();
        permBox.setVisibility(access ? View.GONE : View.VISIBLE);
        new Thread(new Runnable() {
            public void run() {
                final List<Item> items;
                try {
                    items = load(access);
                } catch (final Exception ex) {
                    ui.post(new Runnable() {
                        public void run() {
                            if (gen == generation) summary.setText("기록을 읽지 못했어요: " + ex);
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    public void run() {
                        if (gen == generation && !isFinishing()) render(items);
                    }
                });
            }
        }).start();
    }

    List<Item> load(boolean access) {
        autoAddOnce();
        Set<String> pkgs = tracked();
        Set<String> favSet = favs();
        Map<String, Item> map = new HashMap<String, Item>();
        for (String p : pkgs) {
            Item it = new Item();
            it.pkg = p;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                it.label = String.valueOf(pm.getApplicationLabel(ai));
                it.icon = pm.getApplicationIcon(ai);
            } catch (Exception e) {
                it.label = p + " (삭제됨)";
            }
            it.ownHour = prefs.getInt("rh:" + p, -1);
            it.dayHour = it.ownHour >= 0 && it.ownHour <= 23 ? it.ownHour : resetHour();
            it.fav = favSet.contains(p);
            map.put(p, it);
        }

        // a game's day boundary moved: recount its visible week with the new boundary
        if (access) {
            int globalKey = prefs.getInt("keyHour", 0);
            SharedPreferences.Editor clr = null;
            for (String p : pkgs) {
                int h = map.get(p).dayHour;
                if (prefs.getInt("kh:" + p, globalKey) == h) continue;
                if (clr == null) clr = prefs.edit();
                for (int d = 0; d < DAYS; d++) {
                    String[] key = new String[1];
                    dayStart(d, key, h);
                    clr.remove("t:" + key[0] + ":" + p);
                }
                clr.putInt("kh:" + p, h);
            }
            if (clr != null) clr.commit();
        }

        if (access && prefs.getInt("fixRev", 0) < 1) {
            SharedPreferences.Editor fx = prefs.edit();
            for (String p : pkgs) {
                for (int d = 0; d < DAYS; d++) {
                    String[] key = new String[1];
                    dayStart(d, key, map.get(p).dayHour);
                    fx.remove("t:" + key[0] + ":" + p);
                }
                fx.remove("aa:" + p);
            }
            fx.putInt("fixRev", 1).commit();
        }

        Map<String, ?> stored = prefs.getAll();
        SharedPreferences.Editor ed = prefs.edit();
        Set<String> shownKeys = new HashSet<String>();
        long now = System.currentTimeMillis();
        // games can start their day at different hours: handle each hour as a group
        Map<Integer, Set<String>> byHour = new HashMap<Integer, Set<String>>();
        for (String p : pkgs) {
            Integer h = Integer.valueOf(map.get(p).dayHour);
            Set<String> g = byHour.get(h);
            if (g == null) {
                g = new HashSet<String>();
                byHour.put(h, g);
            }
            g.add(p);
        }
        for (Map.Entry<Integer, Set<String>> grp : byHour.entrySet()) {
        final int gh = grp.getKey().intValue();
        final Set<String> gp = grp.getValue();
        for (int d = 0; d < DAYS; d++) {
            String[] key = new String[1];
            long start = dayStart(d, key, gh);
            long end = Math.min(start + DAY_MS, now);
            Map<String, Long> u = new HashMap<String, Long>();
            Map<String, Long> le = new HashMap<String, Long>();
            if (access) {
                try {
                    u = usage(usm, start, end, gp, le);
                } catch (Exception e) {
                    // keep what was stored
                }
            }
            for (String p : gp) {
                String k = "t:" + key[0] + ":" + p;
                shownKeys.add(k);
                long v = u.containsKey(p) ? u.get(p).longValue() : 0L;
                if (v >= minMs() && le.containsKey(p)
                        && !blocked(stored.get("x:" + key[0] + ":" + p), v, minMs())) {
                    Item ai = map.get(p);
                    ai.autoAnchor = Math.max(ai.autoAnchor, le.get(p).longValue());
                }
                Object old = stored.get(k);
                long was = (old instanceof Long) ? ((Long) old).longValue() : 0L;
                if (v > was) {
                    ed.putLong(k, v);
                } else {
                    v = was;   // system history may have expired; trust our own record
                }
                Item it = map.get(p);
                if (d == 0) {
                    Object rc = stored.get("c:" + key[0] + ":" + p);
                    if (rc instanceof Long && ((Long) rc).longValue() > 0) {
                        it.pc = ((Long) rc).longValue();
                        v += it.pc;
                        Object rl = stored.get("cl:" + key[0] + ":" + p);
                        if (v >= minMs() && rl instanceof Long
                                && !blocked(stored.get("x:" + key[0] + ":" + p), v, minMs())) {
                            it.autoAnchor = Math.max(it.autoAnchor, ((Long) rl).longValue());
                        }
                    }
                }
                boolean man = Boolean.TRUE.equals(stored.get("m:" + key[0] + ":" + p));
                Object xo = stored.get("x:" + key[0] + ":" + p);      // marked not done by hand
                if (d == 0 && Boolean.TRUE.equals(xo)) {             // older versions stored only a flag
                    xo = Long.valueOf(v);
                    ed.putLong("x:" + key[0] + ":" + p, v);
                }
                boolean no = blocked(xo, v, minMs());
                if (d == 0 && xo instanceof Long) it.base = ((Long) xo).longValue();
                it.done[d] = !no && (v >= minMs() || man);
                if (d == 0) {
                    it.manual = man;
                    it.dayKey = key[0];
                }
                it.days[d] = v;
                it.week += v;
                it.total += v;
            }
        }
        }
        // streak and absence, walking back through our own stored days
        long mm = minMs();
        for (String p : pkgs) {
            Item it = map.get(p);
            int first = -1;
            for (int d = 0; d < 400; d++) {
                boolean dn;
                if (d < DAYS) {
                    dn = it.done[d];
                } else {
                    String[] key = new String[1];
                    dayStart(d, key, it.dayHour);
                    Object old = stored.get("t:" + key[0] + ":" + p);
                    long was = (old instanceof Long) ? ((Long) old).longValue() : 0L;
                    dn = !blocked(stored.get("x:" + key[0] + ":" + p), was, mm)
                            && (was >= mm || Boolean.TRUE.equals(stored.get("m:" + key[0] + ":" + p)));
                }
                if (first < 0) {
                    if (dn) {
                        first = d;
                        it.streak = 1;
                    } else if (d >= 60) {
                        break;
                    }
                } else if (dn) {
                    it.streak++;
                } else {
                    break;
                }
            }
            it.missed = first;
            if (first > 1) it.streak = 0;
        }
        // stamina: assume it was spent when a completed play day ended
        for (String p : pkgs) {
            Item it = map.get(p);
            long savedAuto = prefs.getLong("aa:" + p, 0L);
            if (it.autoAnchor > savedAuto) ed.putLong("aa:" + p, it.autoAnchor);
            else it.autoAnchor = savedAuto;
            it.cap = prefs.getInt("sc:" + p, 0);
            it.regen = prefs.getFloat("sr:" + p, 0f);
            it.daily = prefs.getInt("sd:" + p, -1);
            it.upd = prefs.getLong("ud:" + p, 0L);
            it.updCycle = prefs.getInt("uc:" + p, 0);
            it.updTime = prefs.getBoolean("ut:" + p, false);
            it.updDur = it.updTime ? prefs.getLong("ul:" + p, 0L) : 0L;
            if (it.upd > 0 && it.updCycle > 0 && it.upd < todayMidnight()) {
                Calendar uc = Calendar.getInstance();
                uc.setTimeInMillis(it.upd);
                long tm = todayMidnight();
                int guard = 0;
                while (uc.getTimeInMillis() < tm && guard++ < 5000) uc.add(Calendar.DAY_OF_YEAR, it.updCycle);
                it.upd = uc.getTimeInMillis();
                ed.putLong("ud:" + p, it.upd);
            }
            long manT = prefs.getLong("at:" + p, 0L);
            if (manT >= it.autoAnchor && manT > 0) {
                it.aTime = manT;
                it.aVal = prefs.getInt("av:" + p, 0);
            } else {
                it.aTime = it.autoAnchor;
                it.aVal = 0;
            }
        }
        ed.apply();

        // lifetime total: add stored days older than the last week
        for (Map.Entry<String, ?> en : stored.entrySet()) {
            String k = en.getKey();
            if (!k.startsWith("t:") || shownKeys.contains(k)) continue;
            if (!(en.getValue() instanceof Long)) continue;
            int cut = k.indexOf(':', 2);
            if (cut < 0) continue;
            Item it = map.get(k.substring(cut + 1));
            if (it != null) it.total += ((Long) en.getValue()).longValue();
        }

        List<Item> list = new ArrayList<Item>(map.values());
        for (int i = 0; i < list.size(); i++) {
            Item it = list.get(i);
            it.played = it.done[0];
        }
        final int sortMode = prefs.getInt("sortMode", 1);
        final long sortNow = System.currentTimeMillis();
        Collections.sort(list, new Comparator<Item>() {
            public int compare(Item a, Item b) {
                if (a.played != b.played) return a.played ? 1 : -1;   // not played first
                if (a.fav != b.fav) return a.fav ? -1 : 1;            // starred first
                if (sortMode == 1) {
                    long ta = untilFull(a, sortNow), tb = untilFull(b, sortNow);
                    if (ta != tb) return ta < tb ? -1 : 1;            // soonest full first
                } else {
                    double fa = fill(a), fb = fill(b);
                    if (fa != fb) return fa > fb ? -1 : 1;            // fuller stamina first
                }
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return list;
    }

    static String fmt(long ms) {
        long sec = ms / 1000L;
        if (sec < 60) return sec + "초";
        long min = sec / 60L;
        if (min < 60) return min + "분";
        return (min / 60L) + "시간 " + (min % 60L) + "분";
    }

    // ---------- sync with the home server (PC and phone share play records) ----------

    boolean syncOn() {
        return prefs.getString("syncUrl", "").trim().length() > 0 && prefs.getString("syncKey", "").trim().length() > 0;
    }

    static String normName(String s) {
        return s.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    static String dashDay(String k) {
        return k.substring(0, 4) + "-" + k.substring(4, 6) + "-" + k.substring(6, 8);
    }

    String syncCall(String method, String url, String key, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("x-gm-key", key);
            if (body != null) {
                byte[] b = body.getBytes("UTF-8");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(b.length);
                c.getOutputStream().write(b);
            }
            int code = c.getResponseCode();
            if (code == 401) throw new IOException("키가 맞지 않아요");
            if (code != 200) throw new IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Upload this phone's play time, then fetch what other devices played today. */
    void syncNow(final boolean quiet) {
        if (!syncOn()) return;
        new Thread(new Runnable() {
            public void run() {
                try {
                    String base = prefs.getString("syncUrl", "").trim();
                    while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
                    if (!base.startsWith("http")) base = "http://" + base;
                    String key = prefs.getString("syncKey", "").trim();
                    JSONArray entries = new JSONArray();
                    Map<String, String> todayKey = new HashMap<String, String>();   // pkg -> today's key
                    Map<String, String> nameOf = new HashMap<String, String>();     // pkg -> plain name
                    for (String p : tracked()) {
                        String label;
                        try {
                            label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0)));
                        } catch (Exception e) {
                            continue;
                        }
                        nameOf.put(p, normName(label));
                        int h = prefs.getInt("rh:" + p, -1);
                        if (h < 0 || h > 23) h = resetHour();
                        for (int d = 0; d < 2; d++) {
                            String[] k = new String[1];
                            dayStart(d, k, h);
                            if (d == 0) todayKey.put(p, k[0]);
                            Object o = prefs.getAll().get("t:" + k[0] + ":" + p);
                            long ms = (o instanceof Long) ? ((Long) o).longValue() : 0L;
                            if (ms <= 0) continue;
                            JSONObject e = new JSONObject();
                            e.put("day", dashDay(k[0]));
                            e.put("game", label);
                            e.put("ms", ms);
                            e.put("reset", h);
                            e.put("lastEnd", d == 0 ? prefs.getLong("aa:" + p, 0L) : 0L);
                            entries.put(e);
                        }
                    }
                    if (entries.length() > 0) {
                        JSONObject body = new JSONObject();
                        body.put("device", "phone");
                        body.put("entries", entries);
                        syncCall("POST", base + "/api/play", key, body.toString());
                    }
                    Set<String> days = new HashSet<String>(todayKey.values());
                    SharedPreferences.Editor ed = prefs.edit();
                    for (String dk : days) {
                        JSONObject r = new JSONObject(syncCall("GET", base + "/api/day?day=" + dashDay(dk), key, null));
                        JSONObject games = r.optJSONObject("games");
                        if (games == null) continue;
                        for (Map.Entry<String, String> te : todayKey.entrySet()) {
                            if (!te.getValue().equals(dk)) continue;
                            JSONObject g = games.optJSONObject(nameOf.get(te.getKey()));
                            long other = 0, last = 0;
                            if (g != null) {
                                JSONObject dv = g.optJSONObject("devices");
                                if (dv != null) {
                                    java.util.Iterator<String> it = dv.keys();
                                    while (it.hasNext()) {
                                        String dn = it.next();
                                        if (!"phone".equals(dn)) other += dv.optLong(dn, 0L);
                                    }
                                }
                                last = g.optLong("lastEnd", 0L);
                            }
                            ed.putLong("c:" + dk + ":" + te.getKey(), other);
                            if (other > 0) ed.putLong("cl:" + dk + ":" + te.getKey(), last);
                        }
                    }
                    ed.putLong("syncAt", System.currentTimeMillis()).apply();
                    ui.post(new Runnable() {
                        public void run() {
                            if (!isFinishing()) refresh();
                        }
                    });
                    if (!quiet) toast("동기화했어요");
                } catch (Exception e) {
                    if (!quiet) toast("동기화하지 못했어요 (" + e.getMessage() + ")");
                }
            }
        }).start();
    }

    void showSyncDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText url = new EditText(this);
        url.setHint("서버 주소 (예: http://100.x.x.x:8700)");
        url.setSingleLine(true);
        url.setText(prefs.getString("syncUrl", ""));
        final EditText key = new EditText(this);
        key.setHint("키");
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setText(prefs.getString("syncKey", ""));
        box.addView(url);
        box.addView(key);
        long at = prefs.getLong("syncAt", 0L);
        new AlertDialog.Builder(this)
                .setTitle("PC·폰 동기화")
                .setMessage("컴퓨터에서 한 플레이 시간이 오늘 기록에 더해져요."
                        + (at > 0 ? "\n마지막 동기화: " + new SimpleDateFormat("M월 d일 HH:mm", Locale.KOREA).format(new Date(at)) : ""))
                .setView(box)
                .setPositiveButton("저장하고 동기화", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.edit().putString("syncUrl", url.getText().toString().trim())
                                .putString("syncKey", key.getText().toString().trim()).apply();
                        syncNow(false);
                    }
                })
                .setNeutralButton("끄기", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.edit().remove("syncUrl").remove("syncKey").apply();
                        refresh();
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    // ---------- settings ----------

    void showSettings() {
        CharSequence[] items = {
                "게임 추가",
                "게임 여러 개 빼기",
                "자동 완료 기준: " + minMin() + "분 이상",
                "하루 시작: " + resetHour() + "시",
                "정렬: " + (prefs.getInt("sortMode", 1) == 1 ? "가득까지 남은 시간 짧은 순" : "스테미나 많이 찬 순"),
                "스테미나 가득 알림: " + (notifOn() ? "켜짐 (무음)" : "꺼짐"),
                "업데이트 시작·끝 알림: " + (prefs.getBoolean("notifUpd", true) ? "켜짐 (무음)" : "꺼짐"),
                "새 게임 설치되면: " + (prefs.getBoolean("autoNew", true) ? "자동으로 추가" : "추가할지 물어보기"),
                "PC·폰 동기화: " + (syncOn() ? "켜짐" : "꺼짐"),
                "설정 내보내기",
                "설정 가져오기 (붙여넣기)",
                "저장소에서 설정 받기",
                "업데이트 확인 (현재 v" + myVersionName() + ")"
        };
        new AlertDialog.Builder(this)
                .setTitle("설정")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) showAddDialog();
                        else if (which == 1) showRemoveDialog();
                        else if (which == 2) showMinDialog();
                        else if (which == 3) showResetDialog();
                        else if (which == 4) showSortDialog();
                        else if (which == 5) toggleNotif();
                        else if (which == 6) toggleUpdNotif();
                        else if (which == 7) {
                            prefs.edit().putBoolean("autoNew", !prefs.getBoolean("autoNew", true)).apply();
                            Toast.makeText(MainActivity.this, prefs.getBoolean("autoNew", true)
                                    ? "새 게임은 자동으로 추가돼요" : "새 게임이 있으면 물어볼게요", Toast.LENGTH_SHORT).show();
                        }
                        else if (which == 8) showSyncDialog();
                        else if (which == 9) showExport();
                        else if (which == 10) showImport();
                        else if (which == 11) fetchPresets();
                        else checkUpdate();
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    void showRemoveDialog() {
        final List<String> pkgList = new ArrayList<String>(tracked());
        if (pkgList.isEmpty()) {
            Toast.makeText(this, "목록에 게임이 없어요", Toast.LENGTH_SHORT).show();
            return;
        }
        final Map<String, String> labels = new HashMap<String, String>();
        for (int i = 0; i < pkgList.size(); i++) {
            String p = pkgList.get(i);
            String name;
            try {
                name = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0)));
            } catch (Exception e) {
                name = p + " (삭제됨)";
            }
            labels.put(p, name);
        }
        Collections.sort(pkgList, new Comparator<String>() {
            public int compare(String a, String b) {
                return labels.get(a).compareToIgnoreCase(labels.get(b));
            }
        });
        CharSequence[] names = new CharSequence[pkgList.size()];
        for (int i = 0; i < pkgList.size(); i++) names[i] = labels.get(pkgList.get(i));
        final Set<String> drop = new HashSet<String>();
        new AlertDialog.Builder(this)
                .setTitle("뺄 게임을 체크하세요")
                .setMultiChoiceItems(names, new boolean[pkgList.size()],
                        new DialogInterface.OnMultiChoiceClickListener() {
                            public void onClick(DialogInterface d, int which, boolean isChecked) {
                                String p = pkgList.get(which);
                                if (isChecked) drop.add(p);
                                else drop.remove(p);
                            }
                        })
                .setPositiveButton("빼기", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        Set<String> s = tracked();
                        for (String gone : drop) StaminaReceiver.cancel(MainActivity.this, gone);
                        s.removeAll(drop);
                        saveTracked(s);
                        refresh();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    void showMinDialog() {
        CharSequence[] names = new CharSequence[MIN_OPTIONS.length];
        int cur = -1;
        for (int i = 0; i < MIN_OPTIONS.length; i++) {
            names[i] = MIN_OPTIONS[i] + "분 이상";
            if (MIN_OPTIONS[i] == minMin()) cur = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("자동 완료 기준")
                .setSingleChoiceItems(names, cur, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.edit().putInt("minMin", MIN_OPTIONS[which]).apply();
                        d.dismiss();
                        refresh();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ---------- statistics ----------

    static final int SERIES = 0xFF6EA8FF;   // the one hue every statistics bar uses

    void showStats() {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(20), dp(24), dp(20), dp(8));
        top.addView(text("통계", 26, TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = button("닫기", CARD, TEXT);
        close.setPadding(dp(16), dp(8), dp(16), dp(8));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        top.addView(close);
        root.addView(top);

        final LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        seg.setPadding(dp(20), dp(4), dp(20), dp(8));
        root.addView(seg);

        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(4), dp(20), dp(24));
        sc.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final int[] ranges = {7, 30, 0};
        final String[] names = {"최근 7일", "최근 30일", "전체"};
        final TextView[] tabs = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            tabs[i] = button(names[i], CARD, SUB);
            tabs[i].setPadding(dp(14), dp(8), dp(14), dp(8));
            tabs[i].setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    for (int j = 0; j < 3; j++) {
                        tabs[j].setBackground(box(j == idx ? TEXT : CARD, 0, 12));
                        tabs[j].setTextColor(j == idx ? BG : SUB);
                    }
                    fillStats(body, ranges[idx]);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, dp(8), 0);
            seg.addView(tabs[i], lp);
        }
        dlg.setContentView(root);
        dlg.show();
        tabs[0].performClick();
    }

    static String mdOf(String key) {
        try {
            return Integer.parseInt(key.substring(4, 6)) + "/" + Integer.parseInt(key.substring(6, 8));
        } catch (Exception e) {
            return key;
        }
    }

    TextView sectionTitle(String s) {
        TextView t = text(s, 15, TEXT, true);
        t.setPadding(0, dp(20), 0, dp(8));
        return t;
    }

    View tile(String label, String value) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(box(CARD, 0, 14));
        b.setPadding(dp(12), dp(12), dp(12), dp(12));
        b.addView(text(label, 11, SUB, false));
        TextView v = text(value, 16, TEXT, true);
        v.setPadding(0, dp(4), 0, 0);
        b.addView(v);
        return b;
    }

    /** One bar column: optional value on top, bar on a shared baseline, optional label below. */
    View barColumn(long value, long max, int heightDp, String topLabel, String bottomLabel,
            final String tip) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        if (topLabel != null) {
            TextView tv = text(topLabel, 10, SUB, false);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            col.addView(tv);
        }
        LinearLayout holder = new LinearLayout(this);
        holder.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        View bar = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(value > 0 ? SERIES : LINE);
        float r = dp(3);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});     // rounded data end only
        bar.setBackground(g);
        int h = value <= 0 || max <= 0 ? dp(2)
                : Math.max(dp(2), (int) (dp(heightDp) * ((double) value / (double) max)));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h);
        blp.setMargins(dp(1), 0, dp(1), 0);                        // gap between neighbours
        holder.addView(bar, blp);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp));
        hlp.setMargins(0, dp(2), 0, dp(4));
        col.addView(holder, hlp);
        if (bottomLabel != null) {
            TextView bl = text(bottomLabel, 10, SUB, false);
            bl.setGravity(Gravity.CENTER);
            bl.setSingleLine(true);
            col.addView(bl);
        }
        if (tip != null) {
            col.setClickable(true);
            col.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Toast.makeText(MainActivity.this, tip, Toast.LENGTH_SHORT).show();
                }
            });
        }
        return col;
    }

    void fillStats(LinearLayout body, int range) {
        body.removeAllViews();
        Map<String, ?> all = prefs.getAll();
        long mm = minMs();
        int hour = resetHour();

        // which days the period covers
        int n = range;
        if (n <= 0) {
            String earliest = null;
            for (String k : all.keySet()) {
                if (!k.startsWith("t:") || k.length() < 12) continue;
                String dk = k.substring(2, 10);
                if (earliest == null || dk.compareTo(earliest) < 0) earliest = dk;
            }
            n = 1;
            if (earliest != null) {
                String[] key = new String[1];
                for (int back = 0; back < 400; back++) {
                    dayStart(back, key, hour);
                    n = back + 1;
                    if (key[0].compareTo(earliest) <= 0) break;
                }
            }
        }
        String[] keys = new String[n];
        int[] dow = new int[n];
        Map<String, Integer> index = new HashMap<String, Integer>();
        Calendar cal = Calendar.getInstance();
        for (int i = 0; i < n; i++) {                 // i = 0 is the oldest day
            String[] key = new String[1];
            long start = dayStart(n - 1 - i, key, hour);
            keys[i] = key[0];
            index.put(key[0], Integer.valueOf(i));
            cal.setTimeInMillis(start);
            dow[i] = cal.get(Calendar.DAY_OF_WEEK);   // 1 = Sunday
        }

        long[] perDay = new long[n];
        final Map<String, Long> perGame = new HashMap<String, Long>();
        Map<String, Integer> doneDays = new HashMap<String, Integer>();
        long total = 0;
        for (Map.Entry<String, ?> en : all.entrySet()) {
            String k = en.getKey();
            if (k.length() < 12 || k.charAt(10) != ':') continue;
            boolean isTime = k.startsWith("t:"), isMark = k.startsWith("m:");
            if (!isTime && !isMark) continue;
            Integer idx = index.get(k.substring(2, 10));
            if (idx == null) continue;
            String pkg = k.substring(11);
            if (isTime && en.getValue() instanceof Long) {
                long v = ((Long) en.getValue()).longValue();
                if (v <= 0) continue;
                perDay[idx.intValue()] += v;
                add(perGame, pkg, v);
                total += v;
                if (v >= mm) {
                    Integer dd = doneDays.get(pkg);
                    doneDays.put(pkg, Integer.valueOf(dd == null ? 1 : dd.intValue() + 1));
                }
            } else if (isMark && Boolean.TRUE.equals(en.getValue())) {
                Object t = all.get("t:" + k.substring(2));
                long v = t instanceof Long ? ((Long) t).longValue() : 0L;
                if (v < mm) {                          // done by hand, not already counted by time
                    Integer dd = doneDays.get(pkg);
                    doneDays.put(pkg, Integer.valueOf(dd == null ? 1 : dd.intValue() + 1));
                }
            }
        }

        if (total <= 0) {
            TextView none = text("이 기간에 쌓인 기록이 아직 없어요", 14, SUB, false);
            none.setPadding(0, dp(24), 0, 0);
            body.addView(none);
            return;
        }

        int best = 0;
        for (int i = 1; i < n; i++) if (perDay[i] > perDay[best]) best = i;

        // headline numbers
        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        t1.setMargins(0, 0, dp(8), 0);
        LinearLayout.LayoutParams t2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        t2.setMargins(0, 0, dp(8), 0);
        LinearLayout.LayoutParams t3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        tiles.addView(tile("총 플레이 (" + n + "일)", fmt(total)), t1);
        tiles.addView(tile("하루 평균", fmt(total / n)), t2);
        tiles.addView(tile("최다 " + mdOf(keys[best]), fmt(perDay[best])), t3);
        body.addView(tiles);

        // daily totals, at most the last 30 days
        int cn = Math.min(n, 30);
        body.addView(sectionTitle(n > 30 ? "일별 플레이 시간 (최근 30일)" : "일별 플레이 시간"));
        LinearLayout dayBox = new LinearLayout(this);
        dayBox.setOrientation(LinearLayout.VERTICAL);
        dayBox.setBackground(box(CARD, 0, 16));
        dayBox.setPadding(dp(10), dp(12), dp(10), dp(12));
        long dmax = 0;
        for (int i = n - cn; i < n; i++) dmax = Math.max(dmax, perDay[i]);
        dayBox.addView(text("최대 " + fmt(dmax) + " · 막대를 누르면 그날 시간", 11, SUB, false));
        LinearLayout dayRow = new LinearLayout(this);
        dayRow.setOrientation(LinearLayout.HORIZONTAL);
        String week = "일월화수목금토";
        for (int i = n - cn; i < n; i++) {
            String bottom = cn <= 7 ? (i == n - 1 ? "오늘" : String.valueOf(week.charAt(dow[i] - 1))) : null;
            dayRow.addView(barColumn(perDay[i], dmax, 84, null, bottom,
                    mdOf(keys[i]) + " (" + week.charAt(dow[i] - 1) + ") · " + fmt(perDay[i])),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        dayBox.addView(dayRow);
        if (cn > 7) {
            LinearLayout ends = new LinearLayout(this);
            ends.setOrientation(LinearLayout.HORIZONTAL);
            ends.addView(text(mdOf(keys[n - cn]), 10, SUB, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            ends.addView(text("오늘", 10, SUB, false));
            dayBox.addView(ends);
        }
        body.addView(dayBox);

        // average per weekday, Monday first
        if (n >= 7) {
            body.addView(sectionTitle("요일별 평균"));
            long[] wsum = new long[8];
            int[] wcnt = new int[8];
            for (int i = 0; i < n; i++) {
                wsum[dow[i]] += perDay[i];
                wcnt[dow[i]]++;
            }
            long wmax = 0;
            long[] wavg = new long[8];
            for (int d = 1; d <= 7; d++) {
                wavg[d] = wcnt[d] > 0 ? wsum[d] / wcnt[d] : 0;
                wmax = Math.max(wmax, wavg[d]);
            }
            LinearLayout wRow = new LinearLayout(this);
            wRow.setOrientation(LinearLayout.HORIZONTAL);
            wRow.setBackground(box(CARD, 0, 16));
            wRow.setPadding(dp(10), dp(12), dp(10), dp(12));
            int[] order = {2, 3, 4, 5, 6, 7, 1};
            for (int j = 0; j < 7; j++) {
                int d = order[j];
                wRow.addView(barColumn(wavg[d], wmax, 64, shortFmt(wavg[d]),
                        String.valueOf(week.charAt(d - 1)),
                        week.charAt(d - 1) + "요일 평균 · " + fmt(wavg[d])),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            body.addView(wRow);
        }

        // per game, most played first
        body.addView(sectionTitle("게임별"));
        List<String> order = new ArrayList<String>(perGame.keySet());
        Collections.sort(order, new Comparator<String>() {
            public int compare(String a, String b) {
                long x = perGame.get(a).longValue(), y = perGame.get(b).longValue();
                return x == y ? a.compareTo(b) : (x > y ? -1 : 1);
            }
        });
        long gmax = order.isEmpty() ? 0 : perGame.get(order.get(0)).longValue();
        for (int i = 0; i < order.size() && i < 20; i++) {
            String pkg = order.get(i);
            long v = perGame.get(pkg).longValue();
            String label = pkg;
            Drawable icon = null;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                label = String.valueOf(pm.getApplicationLabel(ai));
                icon = pm.getApplicationIcon(ai);
            } catch (Exception e) {
                label = pkg + " (삭제됨)";
            }
            LinearLayout rowV = new LinearLayout(this);
            rowV.setOrientation(LinearLayout.VERTICAL);
            rowV.setBackground(box(CARD, 0, 14));
            rowV.setPadding(dp(12), dp(10), dp(12), dp(10));

            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iv = new ImageView(this);
            if (icon != null) iv.setImageDrawable(icon);
            line.addView(iv, new LinearLayout.LayoutParams(dp(28), dp(28)));
            TextView nm = text(label, 14, TEXT, true);
            nm.setSingleLine(true);
            nm.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nlp.setMargins(dp(10), 0, dp(8), 0);
            line.addView(nm, nlp);
            line.addView(text(fmt(v) + " · " + Math.round(100.0 * v / total) + "%", 13, TEXT, false));
            rowV.addView(line);

            LinearLayout track = new LinearLayout(this);
            track.setBackground(box(LINE, 0, 3));
            View fill = new View(this);
            fill.setBackground(box(SERIES, 0, 3));
            float frac = gmax > 0 ? (float) v / (float) gmax : 0f;
            track.setWeightSum(1f);
            track.addView(fill, new LinearLayout.LayoutParams(0, dp(6), Math.max(0.01f, frac)));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
            tlp.setMargins(0, dp(8), 0, dp(6));
            rowV.addView(track, tlp);

            Integer dd = doneDays.get(pkg);
            rowV.addView(text("완료 " + (dd == null ? 0 : dd.intValue()) + "일 / " + n + "일", 11, SUB, false));

            LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp2.setMargins(0, 0, 0, dp(8));
            body.addView(rowV, rlp2);
        }
    }

    // ---------- stamina notifications ----------

    boolean notifOn() {
        return prefs.getBoolean("notif", true);
    }

    boolean canNotify() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
    }

    void askNotifyPermission() {
        if (!canNotify()) {
            try {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
            } catch (Exception e) {
                // the system settings page still lets the user allow it
            }
        }
    }

    void armNotifications(List<Item> items) {
        boolean on = notifOn();
        boolean any = false;
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (on && it.cap > 0) {
                any = true;
                int sv = stamNow(it);
                long fa = sv >= 0 && sv < it.cap ? fullAt(it) : Long.MAX_VALUE;
                if (fa != Long.MAX_VALUE && fa > System.currentTimeMillis()) {
                    StaminaReceiver.schedule(this, it.pkg, it.label, fa, it.aTime);
                    continue;
                }
            }
            StaminaReceiver.cancel(this, it.pkg);
        }
        boolean uon = prefs.getBoolean("notifUpd", true);
        long nowU = System.currentTimeMillis();
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            long st = 0, en = 0;
            if (uon && it.upd > 0 && it.updTime) {
                any = true;
                st = nextOccurrence(it.upd, it.updCycle, nowU);
                if (it.updDur > 0) en = nextOccurrence(it.upd + it.updDur, it.updCycle, nowU);
            }
            if (st > nowU) StaminaReceiver.scheduleUpd(this, it.pkg, it.label, "s", st);
            else StaminaReceiver.cancelUpd(this, it.pkg, "s");
            if (en > nowU) StaminaReceiver.scheduleUpd(this, it.pkg, it.label, "e", en);
            else StaminaReceiver.cancelUpd(this, it.pkg, "e");
        }
        if (any && !prefs.getBoolean("askedNotif", false)) {
            prefs.edit().putBoolean("askedNotif", true).apply();
            askNotifyPermission();
        }
    }

    /** The given moment, or its next repeat after now when the update repeats. */
    static long nextOccurrence(long t, int cycleDays, long now) {
        if (t > now || cycleDays <= 0) return t;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        int guard = 0;
        while (c.getTimeInMillis() <= now && guard++ < 5000) c.add(Calendar.DAY_OF_YEAR, cycleDays);
        return c.getTimeInMillis();
    }

    void toggleUpdNotif() {
        boolean on = !prefs.getBoolean("notifUpd", true);
        prefs.edit().putBoolean("notifUpd", on).apply();
        if (on) askNotifyPermission();
        Toast.makeText(this, on ? "업데이트 시작과 끝에 무음 알림을 보내요" : "업데이트 알림을 껐어요",
                Toast.LENGTH_SHORT).show();
        refresh();
    }

    void toggleNotif() {
        boolean on = !notifOn();
        prefs.edit().putBoolean("notif", on).apply();
        if (on) askNotifyPermission();
        Toast.makeText(this, on ? "스테미나가 가득 차면 무음 알림을 보내요" : "스테미나 알림을 껐어요",
                Toast.LENGTH_SHORT).show();
        refresh();
    }

    // ---------- export / import ----------

    String exportJson(boolean withLinks) throws Exception {
        JSONObject o = new JSONObject();
        o.put("format", 1);
        o.put("minMin", minMin());
        o.put("resetHour", resetHour());
        o.put("sortMode", prefs.getInt("sortMode", 1));
        JSONArray arr = new JSONArray();
        List<String> pkgs = new ArrayList<String>(tracked());
        Collections.sort(pkgs);
        for (int i = 0; i < pkgs.size(); i++) {
            String p = pkgs.get(i);
            JSONObject g = new JSONObject();
            g.put("pkg", p);
            try {
                g.put("name", String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0))));
            } catch (Exception e) {
                // not installed any more; the package id is enough
            }
            int cap = prefs.getInt("sc:" + p, 0);
            if (cap > 0) {
                g.put("cap", cap);
                g.put("regen", Math.round(prefs.getFloat("sr:" + p, 0f) * 1000.0) / 1000.0);
                g.put("daily", prefs.getInt("sd:" + p, -1));
            }
            long ud = prefs.getLong("ud:" + p, 0L);
            if (ud > 0) {
                g.put("upd", ud);
                g.put("updTime", prefs.getBoolean("ut:" + p, false));
                g.put("updDur", prefs.getLong("ul:" + p, 0L));
            }
            int uc = prefs.getInt("uc:" + p, 0);
            if (uc > 0) g.put("updCycle", uc);
            int rh = prefs.getInt("rh:" + p, -1);
            if (rh >= 0) g.put("dayStart", rh);
            if (withLinks) {
                String u = prefs.getString("u:" + p, null);
                if (u != null) g.put("link", u);
            }
            arr.put(g);
        }
        o.put("games", arr);
        return o.toString(1);
    }

    void showExport() {
        CharSequence[] items = {
                "백업용으로 공유 (내 링크 포함)",
                "저장소 올리기용으로 공유 (내 링크 제외)",
                "클립보드에 복사 (내 링크 포함)"
        };
        new AlertDialog.Builder(this)
                .setTitle("설정 내보내기")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        try {
                            String js = exportJson(which != 1);
                            if (which == 2) {
                                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                                cm.setPrimaryClip(ClipData.newPlainText("게임 관리 설정", js));
                                Toast.makeText(MainActivity.this, "복사했어요", Toast.LENGTH_SHORT).show();
                            } else {
                                Intent i = new Intent(Intent.ACTION_SEND);
                                i.setType("text/plain");
                                i.putExtra(Intent.EXTRA_SUBJECT, "게임 관리 설정");
                                i.putExtra(Intent.EXTRA_TEXT, js);
                                startActivity(Intent.createChooser(i, "설정 내보내기"));
                            }
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "내보내지 못했어요: " + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    void showImport() {
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(4), dp(20), 0);
        final EditText in = new EditText(this);
        in.setHint("내보낸 설정 텍스트를 붙여 넣으세요");
        in.setMinLines(4);
        in.setMaxLines(8);
        in.setGravity(Gravity.TOP);
        in.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(in, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("설정 가져오기")
                .setView(box)
                .setPositiveButton("가져오기", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        confirmApply(in.getText().toString(), "붙여 넣은 설정");
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    void fetchPresets() {
        Toast.makeText(this, "저장소에서 설정 받는 중…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                try {
                    final String js = httpText(RAW + "presets.json?t=" + System.currentTimeMillis());
                    ui.post(new Runnable() {
                        public void run() {
                            if (!isFinishing()) confirmApply(js, "저장소 설정");
                        }
                    });
                } catch (Exception e) {
                    if ("HTTP 404".equals(e.getMessage())) toast("저장소에 올려둔 설정이 아직 없어요");
                    else toast("설정을 받지 못했어요 (" + e.getMessage() + ")");
                }
            }
        }).start();
    }

    void confirmApply(String raw, String what) {
        final JSONObject o;
        final JSONArray games;
        try {
            int a = raw.indexOf('{'), b = raw.lastIndexOf('}');
            o = new JSONObject(raw.substring(a, b + 1));
            games = o.optJSONArray("games") == null ? new JSONArray() : o.optJSONArray("games");
        } catch (Exception e) {
            Toast.makeText(this, "설정 텍스트를 읽지 못했어요. 내보낸 내용 전체를 붙여 넣어 주세요.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(what + " 적용")
                .setMessage("게임 " + games.length() + "개의 스테미나·업데이트 설정과 완료 기준, 하루 시작, 정렬을 덮어써요. "
                        + "플레이 기록은 그대로예요.")
                .setPositiveButton("적용", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        applySettings(o, games);
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    void applySettings(JSONObject o, JSONArray games) {
        SharedPreferences.Editor e = prefs.edit();
        int mm = o.optInt("minMin", 0);
        if (mm > 0) e.putInt("minMin", mm);
        int rh = o.optInt("resetHour", -1);
        if (rh >= 0 && rh <= 23) e.putInt("resetHour", rh);
        int sm = o.optInt("sortMode", -1);
        if (sm == 0 || sm == 1) e.putInt("sortMode", sm);
        Set<String> t = tracked();
        int added = 0;
        for (int i = 0; i < games.length(); i++) {
            JSONObject g = games.optJSONObject(i);
            if (g == null) continue;
            String p = g.optString("pkg", "");
            if (p.length() == 0 || p.indexOf(':') >= 0) continue;
            try {
                pm.getApplicationInfo(p, 0);
                if (t.add(p)) added++;      // only games installed on this phone join the list
            } catch (Exception ex) {
                // not installed here; keep its settings for later
            }
            int cap = g.optInt("cap", 0);
            if (cap > 0) {
                e.putInt("sc:" + p, cap);
                e.putFloat("sr:" + p, (float) Math.max(0.0, g.optDouble("regen", 0.0)));
                int day = g.optInt("daily", -1);
                e.putInt("sd:" + p, day >= 0 && day <= 23 ? day : -1);
            }
            long ud = g.optLong("upd", 0L);
            if (ud > 0) {
                e.putLong("ud:" + p, ud);
                e.putBoolean("ut:" + p, g.optBoolean("updTime", false));
                long dur = g.optLong("updDur", 0L);
                if (dur > 0) e.putLong("ul:" + p, dur);
                else e.remove("ul:" + p);
            }
            int uc = g.optInt("updCycle", 0);
            if (uc > 0) e.putInt("uc:" + p, uc);
            int ds = g.optInt("dayStart", -1);
            if (ds >= 0 && ds <= 23) e.putInt("rh:" + p, ds);
            String link = g.optString("link", "");
            if (link.startsWith("http://") || link.startsWith("https://")) e.putString("u:" + p, link);
        }
        e.putStringSet("pkgs", new HashSet<String>(t)).apply();
        Toast.makeText(this, "설정을 적용했어요" + (added > 0 ? " (게임 " + added + "개 추가)" : ""),
                Toast.LENGTH_LONG).show();
        refresh();
    }

    void showSortDialog() {
        CharSequence[] names = {"스테미나 많이 찬 순 (비율)", "가득까지 남은 시간 짧은 순"};
        new AlertDialog.Builder(this)
                .setTitle("정렬 기준 (안 한 게임이 항상 먼저)")
                .setSingleChoiceItems(names, prefs.getInt("sortMode", 1), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.edit().putInt("sortMode", which).apply();
                        d.dismiss();
                        refresh();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    void showResetDialog() {
        CharSequence[] names = new CharSequence[RESET_HOURS.length];
        int cur = -1;
        for (int i = 0; i < RESET_HOURS.length; i++) {
            names[i] = RESET_HOURS[i] == 0 ? "0시 (자정)" : "오전 " + RESET_HOURS[i] + "시";
            if (RESET_HOURS[i] == resetHour()) cur = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("하루 시작 시각")
                .setSingleChoiceItems(names, cur, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.edit().putInt("resetHour", RESET_HOURS[which]).apply();
                        d.dismiss();
                        refresh();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }

    // ---------- update ----------

    int myVersion() {
        try {
            return pm.getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    String myVersionName() {
        try {
            return String.valueOf(pm.getPackageInfo(getPackageName(), 0).versionName);
        } catch (Exception e) {
            return "?";
        }
    }

    void toast(final String msg) {
        ui.post(new Runnable() {
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) GameManager");
        int code = c.getResponseCode();
        if (code != 200) {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        return c;
    }

    String httpText(String url) throws IOException {
        HttpURLConnection c = open(url);
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    void checkUpdate() {
        Toast.makeText(this, "새 버전 확인 중…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            public void run() {
                try {
                    HttpURLConnection c = open(RAW + "version.json?t=" + System.currentTimeMillis());
                    InputStream in = c.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    c.disconnect();
                    JSONObject o = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
                    final int code = o.getInt("versionCode");
                    final String name = o.optString("versionName", String.valueOf(code));
                    final String notes = o.optString("notes", "");
                    final String apk = o.optString("apk", "game-manager.apk");
                    ui.post(new Runnable() {
                        public void run() {
                            if (isFinishing()) return;
                            if (code <= myVersion()) {
                                Toast.makeText(MainActivity.this, "이미 최신 버전이에요 (v" + myVersionName() + ")",
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("새 버전 v" + name)
                                    .setMessage(notes.length() > 0 ? notes : "새 버전이 있어요.")
                                    .setPositiveButton("받으러 가기", new DialogInterface.OnClickListener() {
                                        public void onClick(DialogInterface d, int which) {
                                            downloadAndInstall(apk);
                                        }
                                    })
                                    .setNegativeButton("나중에", null)
                                    .show();
                        }
                    });
                } catch (Exception e) {
                    toast("업데이트 정보를 못 가져왔어요 (" + e.getMessage()
                            + "). 인터넷 연결과 저장소 공개 여부를 확인해 주세요.");
                }
            }
        }).start();
    }

    /** Hands the download to the browser; the user installs the file from there. */
    void downloadAndInstall(String apk) {
        Toast.makeText(this, "브라우저에서 받은 파일을 열어 설치해 주세요", Toast.LENGTH_LONG).show();
        openUrl("https://github.com/qotnl111/mobilemaneger/raw/main/" + apk);
    }

    // ---------- add dialog ----------

    void showAddDialog() {
        List<ResolveInfo> l = launchables();
        final List<String> pkgList = new ArrayList<String>();
        final Map<String, String> labels = new HashMap<String, String>();
        final Set<String> games = new HashSet<String>();
        for (int i = 0; i < l.size(); i++) {
            ResolveInfo r = l.get(i);
            if (r.activityInfo == null) continue;
            String p = r.activityInfo.packageName;
            if (p == null || p.equals(getPackageName()) || labels.containsKey(p)) continue;
            String name;
            try {
                name = String.valueOf(r.loadLabel(pm));
            } catch (Exception e) {
                name = p;
            }
            labels.put(p, name);
            pkgList.add(p);
            if (isGame(r.activityInfo.applicationInfo)) games.add(p);
        }
        Collections.sort(pkgList, new Comparator<String>() {
            public int compare(String a, String b) {
                boolean ga = games.contains(a), gb = games.contains(b);
                if (ga != gb) return ga ? -1 : 1;   // games first
                return labels.get(a).compareToIgnoreCase(labels.get(b));
            }
        });
        final Set<String> sel = tracked();
        CharSequence[] names = new CharSequence[pkgList.size()];
        boolean[] checked = new boolean[pkgList.size()];
        for (int i = 0; i < pkgList.size(); i++) {
            String p = pkgList.get(i);
            names[i] = (games.contains(p) ? "🎮 " : "") + labels.get(p);
            checked[i] = sel.contains(p);
        }
        new AlertDialog.Builder(this)
                .setTitle("관리할 게임 선택")
                .setMultiChoiceItems(names, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    public void onClick(DialogInterface d, int which, boolean isChecked) {
                        String p = pkgList.get(which);
                        if (isChecked) sel.add(p);
                        else sel.remove(p);
                    }
                })
                .setPositiveButton("저장", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        saveTracked(sel);
                        refresh();
                    }
                })
                .setNegativeButton("취소", null)
                .show();
    }
}

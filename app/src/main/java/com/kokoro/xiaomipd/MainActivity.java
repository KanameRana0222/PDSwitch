package com.kokoro.xiaomipd;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 小米 PD 控制台
 * - 通过 su 批量读取充电相关 sysfs 节点（普通 App 受 SELinux 限制无法直接读取）
 * - 展示 VBUS 电压/电流、PD 协议类型、电池电压/电流/温度等
 * - 通过 su 写入 pd_verifed（0/1）并在写入后读回验证
 *
 * 说明：KernelSU 没有自动授权弹窗，需要先在 KernelSU 管理器 ->
 * 超级用户 -> 找到本应用 -> 打开「超级用户」开关。
 */
public class MainActivity extends Activity {

    private static final String BAT = "/sys/class/power_supply/battery/";
    private static final String USB = "/sys/class/power_supply/usb/";
    private static final String UCSI = "/sys/class/power_supply/ucsi-source-psy-soc:qcom,pmic_glink:qcom,ucsi1/";
    private static final String QCOM = "/sys/class/qcom-battery/";

    private static final String[] PD_CANDIDATES = {
            "/sys/class/qcom-battery/pd_verifed",
            "/sys/class/Charging_Adapter/pd_adapter/usbpd_verifed",
            "/sys/class/subpmic-battery/pd_verifed"
    };

    private static final String[] READ_PATHS = {
            BAT + "status",
            BAT + "capacity",
            BAT + "voltage_now",
            BAT + "current_now",
            BAT + "temp",
            BAT + "cycle_count",
            BAT + "charge_full",
            BAT + "charge_full_design",
            USB + "online",
            USB + "voltage_now",
            USB + "current_now",
            USB + "voltage_max",
            USB + "current_max",
            USB + "type",
            UCSI + "usb_type",
            UCSI + "voltage_min",
            UCSI + "voltage_max",
            UCSI + "current_max",
            QCOM + "real_type",
            QCOM + "usb_real_type",
            QCOM + "power_max",
            QCOM + "quick_charge_type",
            QCOM + "authentic",
            QCOM + "soc_decimal",
            QCOM + "tx_adapter",
            QCOM + "soh",
            QCOM + "pmic_ibat",
            "/sys/class/usb_power_delivery/pd0/revision",
            "/sys/class/usb_power_delivery/pd1/revision",
            PD_CANDIDATES[0],
            PD_CANDIDATES[1],
            PD_CANDIDATES[2]
    };

    private static final int C_BG = 0xFF0E1116;
    private static final int C_CARD = 0xFF181C24;
    private static final int C_STROKE = 0xFF2A3140;
    private static final int C_TEXT = 0xFFF3F5F9;
    private static final int C_MUTED = 0xFF8E98AC;
    private static final int C_GREEN = 0xFF4ADE80;
    private static final int C_AMBER = 0xFFFBBF24;
    private static final int C_RED = 0xFFF87171;
    private static final int C_BTN = 0xFF253041;
    private static final int C_BTN_ON = 0xFF1F6F43;
    private static final int C_BTN_OFF = 0xFF3A4252;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean refreshing = new AtomicBoolean(false);
    private final AtomicBoolean writing = new AtomicBoolean(false);

    private final Map<String, String> snap = new HashMap<>();
    private volatile boolean rootOk = false;
    private String activePdPath = PD_CANDIDATES[0];

    // Root card
    private TextView rootDot;
    private TextView rootTitle;
    private TextView rootSub;
    private Button btnRoot;

    // Power card
    private TextView bigPower;
    private TextView powerSub;
    private TextView vbusVal;
    private TextView ibusVal;
    private TextView pinVal;
    private TextView pdTypeVal;
    private TextView pdRevVal;
    private TextView contractVal;
    private TextView ucsiRangeVal;
    private TextView qcomTypeVal;
    private TextView vbatVal;
    private TextView ibatVal;
    private TextView pbatVal;
    private TextView capTempVal;
    private TextView statusVal;
    private TextView sohVal;
    private TextView authVal;

    // PPS card
    private TextView pvPathLabel;
    private TextView ppsBadge;
    private TextView powerMaxVal;
    private TextView quickVal;
    private TextView txVal;
    private Button btnOn;
    private Button btnOff;

    // Log
    private TextView logView;
    private final StringBuilder logBuf = new StringBuilder();

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refreshNow();
            ui.postDelayed(this, rootOk ? 1000 : 2000);
        }
    };

    private final String readCommand = buildReadCommand();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(C_BG);
        w.setNavigationBarColor(C_BG);

        setContentView(buildUi());
        ui.post(refresher);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(refresher);
        ui.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(refresher);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacks(refresher);
        executor.shutdownNow();
    }

    // ---------------------------------------------------------------------
    // UI
    // ---------------------------------------------------------------------

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        root.setPadding(p, dp(22), p, dp(36));
        sv.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Title
        root.addView(text("Xiaomi PD 控制台", 26, C_TEXT, Typeface.BOLD));
        String dev = android.os.Build.MODEL + " · " + android.os.Build.DISPLAY;
        String kver = System.getProperty("os.version", "?");
        TextView subtitle = text(dev + "\n内核 " + kver, 12, C_MUTED, Typeface.NORMAL);
        subtitle.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subLp.bottomMargin = dp(18);
        root.addView(subtitle, subLp);

        // ---- Root card ----
        LinearLayout rootCard = card();
        LinearLayout rootRow = new LinearLayout(this);
        rootRow.setOrientation(LinearLayout.HORIZONTAL);
        rootRow.setGravity(Gravity.CENTER_VERTICAL);

        rootDot = text("●", 18, C_AMBER, Typeface.NORMAL);
        rootRow.addView(rootDot);

        LinearLayout rootTexts = new LinearLayout(this);
        rootTexts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rtLp.leftMargin = dp(10);
        rootTitle = text("正在检测 su …", 16, C_TEXT, Typeface.BOLD);
        rootSub = text("KernelSU 无弹窗：请在 超级用户 → PD 控制台 打开开关", 11, C_MUTED, Typeface.NORMAL);
        rootSub.setLineSpacing(dp(2), 1f);
        rootTexts.addView(rootTitle);
        rootTexts.addView(rootSub);
        rootRow.addView(rootTexts, rtLp);

        btnRoot = button("检测 su", C_BTN, C_TEXT);
        btnRoot.setOnClickListener(v -> {
            log("检测 su …");
            refreshNow();
        });
        rootRow.addView(btnRoot);
        rootCard.addView(rootRow);
        root.addView(rootCard);

        // ---- Power card ----
        LinearLayout powerCard = card();
        powerCard.addView(sectionLabel("当前充电状态"));
        bigPower = text("—", 40, C_TEXT, Typeface.BOLD);
        LinearLayout.LayoutParams bpLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bpLp.topMargin = dp(6);
        powerCard.addView(bigPower, bpLp);
        powerSub = text("读取中 …", 13, C_MUTED, Typeface.NORMAL);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psLp.topMargin = dp(2);
        psLp.bottomMargin = dp(10);
        powerCard.addView(powerSub, psLp);
        powerCard.addView(divider());

        vbusVal = addRow(powerCard, "PD 握手电压（VBUS）");
        ibusVal = addRow(powerCard, "输入电流");
        pinVal = addRow(powerCard, "输入功率");
        pdTypeVal = addRow(powerCard, "PD 协议 / 档位");
        pdRevVal = addRow(powerCard, "PD 修订版本");
        contractVal = addRow(powerCard, "当前合同上限");
        ucsiRangeVal = addRow(powerCard, "UCSI 档位范围");
        qcomTypeVal = addRow(powerCard, "QCOM 实时类型");
        powerCard.addView(divider());
        vbatVal = addRow(powerCard, "电池电压");
        ibatVal = addRow(powerCard, "电池电流");
        pbatVal = addRow(powerCard, "电池侧功率");
        capTempVal = addRow(powerCard, "电量 / 温度");
        statusVal = addRow(powerCard, "电池状态");
        sohVal = addRow(powerCard, "SOH / 循环次数");
        authVal = addRow(powerCard, "认证 / soc_decimal");
        root.addView(powerCard);

        // ---- PPS card ----
        LinearLayout ppsCard = card();
        LinearLayout ppsHead = new LinearLayout(this);
        ppsHead.setOrientation(LinearLayout.HORIZONTAL);
        ppsHead.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout ppsTitles = new LinearLayout(this);
        ppsTitles.setOrientation(LinearLayout.VERTICAL);
        ppsTitles.addView(text("公版 PPS 开关", 16, C_TEXT, Typeface.BOLD));
        pvPathLabel = text(activePdPath, 10, C_MUTED, Typeface.NORMAL);
        pvPathLabel.setTypeface(Typeface.MONOSPACE);
        ppsTitles.addView(pvPathLabel);
        ppsHead.addView(ppsTitles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ppsBadge = text("pd_verifed = ?", 13, C_TEXT, Typeface.BOLD);
        ppsBadge.setPadding(dp(10), dp(6), dp(10), dp(6));
        ppsHead.addView(ppsBadge);
        ppsCard.addView(ppsHead);

        TextView ppsDesc = text(
                "1 = 放行公版 PPS / PD 高压通路（公版 PPS 充电器可跑高功率，同时小米 MiPPS 澎湃秒充失效）；"
                        + "0 = 默认状态。需要 root，写入后立即读回验证。拔电或重启后该值可能自动复位。",
                12, C_MUTED, Typeface.NORMAL);
        ppsDesc.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams pdLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pdLp.topMargin = dp(10);
        pdLp.bottomMargin = dp(12);
        ppsCard.addView(ppsDesc, pdLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnOn = button("设为 1 · 启用公版 PPS", C_BTN_ON, Color.WHITE);
        btnOff = button("设为 0 · 恢复默认", C_BTN_OFF, C_TEXT);
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        b1.rightMargin = dp(8);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(46), 1f);
        btnOn.setOnClickListener(v -> writePdVerifed(1));
        btnOff.setOnClickListener(v -> writePdVerifed(0));
        btnRow.addView(btnOn, b1);
        btnRow.addView(btnOff, b2);
        ppsCard.addView(btnRow);

        ppsCard.addView(divider());
        powerMaxVal = addRow(ppsCard, "power_max");
        quickVal = addRow(ppsCard, "quick_charge_type");
        txVal = addRow(ppsCard, "tx_adapter");
        root.addView(ppsCard);

        // ---- Log card ----
        LinearLayout logCard = card();
        logCard.addView(sectionLabel("操作日志"));
        logView = text("(暂无操作)", 11, C_MUTED, Typeface.NORMAL);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ll.topMargin = dp(6);
        logCard.addView(logView, ll);
        root.addView(logCard);

        TextView foot = text("每 1 秒自动刷新 · 全部数据通过 su 读取自 /sys/class 节点", 10, C_MUTED, Typeface.NORMAL);
        foot.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.topMargin = dp(2);
        root.addView(foot, fl);

        return sv;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_CARD);
        g.setCornerRadius(dp(18));
        g.setStroke(dp(1), C_STROKE);
        l.setBackground(g);
        int p = dp(16);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        l.setLayoutParams(lp);
        return l;
    }

    private TextView sectionLabel(String s) {
        TextView t = text(s, 11, C_MUTED, Typeface.BOLD);
        t.setLetterSpacing(0.08f);
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(C_STROKE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.6f)));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(4);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView addRow(LinearLayout parent, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        TextView l = text(label, 13, C_MUTED, Typeface.NORMAL);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = text("—", 13, C_TEXT, Typeface.BOLD);
        v.setGravity(Gravity.END);
        v.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        row.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        parent.addView(row);
        return v;
    }

    private TextView text(String s, float sp, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, style));
        return t;
    }

    private Button button(String s, int bg, int fg) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(14), dp(9), dp(14), dp(9));
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(dp(12));
        b.setBackground(g);
        b.setStateListAnimator(null);
        return b;
    }

    private void updateBadge(String pv) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        if ("1".equals(pv)) {
            g.setColor(0xFF163A25);
            g.setStroke(dp(1), C_GREEN);
            ppsBadge.setTextColor(C_GREEN);
            ppsBadge.setText("pd_verifed = 1");
        } else if ("0".equals(pv)) {
            g.setColor(C_BTN);
            g.setStroke(dp(1), C_STROKE);
            ppsBadge.setTextColor(C_TEXT);
            ppsBadge.setText("pd_verifed = 0");
        } else {
            g.setColor(0xFF3A1D1D);
            g.setStroke(dp(1), C_RED);
            ppsBadge.setTextColor(C_RED);
            ppsBadge.setText("pd_verifed = ?");
        }
        ppsBadge.setBackground(g);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    // ---------------------------------------------------------------------
    // su / refresh / write
    // ---------------------------------------------------------------------

    private String buildReadCommand() {
        StringBuilder sb = new StringBuilder("id; ");
        for (String path : READ_PATHS) {
            sb.append("printf '\\n@@%s\\n' '").append(path).append("'; ");
            sb.append("cat '").append(path).append("' 2>/dev/null; ");
        }
        sb.append("printf '\\n@@END\\n'");
        return sb.toString();
    }

    private void refreshNow() {
        if (refreshing.getAndSet(true)) return;
        executor.execute(() -> {
            CmdResult r = runSu(readCommand, 8);
            Map<String, String> parsed = parseBatch(r.out);
            boolean nowRoot = r.code == 0 && parsed.containsKey("id") && parsed.get("id").contains("uid=0");
            ui.post(() -> {
                refreshing.set(false);
                boolean wasRoot = rootOk;
                rootOk = nowRoot;
                if (nowRoot) {
                    snap.clear();
                    snap.putAll(parsed);
                    if (!wasRoot) {
                        log("su 授权成功：" + firstLine(parsed.get("id")));
                    }
                } else {
                    snap.clear();
                    if (wasRoot) {
                        log("su 不可用：" + firstLine(r.out));
                    }
                }
                render();
            });
        });
    }

    private void writePdVerifed(int value) {
        if (writing.getAndSet(true)) return;
        btnOn.setEnabled(false);
        btnOff.setEnabled(false);
        activePdPath = detectPdPath();
        final String path = activePdPath;
        log("写入 " + path + " = " + value + " …");

        executor.execute(() -> {
            CmdResult r = runSu("echo " + value + " > '" + path + "' && cat '" + path + "'", 15);
            String after = lastLine(r.out);
            runOnUiThread(() -> {
                writing.set(false);
                btnOn.setEnabled(true);
                btnOff.setEnabled(true);
                int a = parseInt(after, -1);
                if (r.code == 0 && a == value) {
                    log("成功：读回 " + after);
                    toast("pd_verifed = " + after);
                } else {
                    log("失败 rc=" + r.code + " 读回=" + after + " · " + firstLine(r.out));
                    toast("写入失败，请查看日志");
                }
                refreshNow();
            });
        });
    }

    private String detectPdPath() {
        for (String p : PD_CANDIDATES) {
            if (snap.get(p) != null) return p;
        }
        return PD_CANDIDATES[0];
    }

    private CmdResult runSu(String cmd, int timeoutSec) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
            pb.redirectErrorStream(true);
            p = pb.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(line);
                }
            }
            boolean done = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!done) {
                p.destroy();
                return new CmdResult(-1, sb + "\n(timeout)");
            }
            return new CmdResult(p.exitValue(), sb.toString().trim());
        } catch (Exception e) {
            String msg = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            return new CmdResult(-1, msg);
        } finally {
            if (p != null) p.destroy();
        }
    }

    private static Map<String, String> parseBatch(String out) {
        Map<String, String> map = new HashMap<>();
        if (out == null) return map;
        String key = "id";
        StringBuilder val = new StringBuilder();
        for (String line : out.split("\n", -1)) {
            if (line.startsWith("@@")) {
                map.put(key, val.toString().trim());
                key = line.substring(2);
                val.setLength(0);
            } else {
                if (val.length() > 0) val.append('\n');
                val.append(line);
            }
        }
        String last = val.toString().trim();
        if (!last.isEmpty()) map.put(key, last);
        return map;
    }

    // ---------------------------------------------------------------------
    // render
    // ---------------------------------------------------------------------

    private void render() {
        if (!rootOk) {
            rootDot.setTextColor(C_RED);
            rootTitle.setText("未获得 Root");
            rootSub.setText("KernelSU 无弹窗：请打开 KernelSU → 超级用户 → 搜索「PD 控制台」→ 进详情打开「超级用户」开关，再点右侧「检测 su」");
            btnOn.setEnabled(true);
            btnOff.setEnabled(true);
            bigPower.setText("需要 Root");
            powerSub.setText("授权后自动读取充电 sysfs 节点");
            setDash(vbusVal, ibusVal, pinVal, pdTypeVal, pdRevVal, contractVal, ucsiRangeVal, qcomTypeVal,
                    vbatVal, ibatVal, pbatVal, capTempVal, statusVal, sohVal, authVal, powerMaxVal, quickVal, txVal);
            updateBadge(null);
            return;
        }

        rootDot.setTextColor(C_GREEN);
        rootTitle.setText("Root 已授权");
        rootSub.setText(firstLine(v("id")));

        // USB input
        boolean usbOn = "1".equals(v(USB + "online"));
        double vbus = num(v(USB + "voltage_now")) / 1e6;
        double ibus = num(v(USB + "current_now")) / 1e6;
        double pin = vbus * ibus;
        double vmax = num(v(USB + "voltage_max")) / 1e6;
        double imax = num(v(USB + "current_max")) / 1e6;

        if (usbOn && ibus > 0.001) {
            bigPower.setText(String.format(Locale.US, "%.1f W", pin));
            powerSub.setText(String.format(Locale.US, "VBUS %.2f V · 输入 %.2f A（%d mA）", vbus, ibus, Math.round(ibus * 1000)));
        } else if (usbOn) {
            bigPower.setText("已连接");
            powerSub.setText(String.format(Locale.US, "VBUS %.2f V · 无输入电流", vbus));
        } else {
            bigPower.setText("未连接");
            powerSub.setText("未检测到 USB 输入");
        }

        vbusVal.setText(usbOn ? String.format(Locale.US, "%.2f V", vbus) : "—");
        ibusVal.setText(usbOn ? String.format(Locale.US, "%.2f A（%d mA）", ibus, Math.round(ibus * 1000)) : "—");
        pinVal.setText(usbOn ? String.format(Locale.US, "%.2f W", pin) : "—");

        String ucsiType = v(UCSI + "usb_type");
        String usbType = v(USB + "type");
        pdTypeVal.setText(ucsiType != null ? ucsiType : (usbType != null ? usbType : "—"));

        String rev = v("/sys/class/usb_power_delivery/pd0/revision");
        if (rev == null) rev = v("/sys/class/usb_power_delivery/pd1/revision");
        pdRevVal.setText(rev != null ? ("PD " + rev) : "—");

        contractVal.setText(String.format(Locale.US, "%.2f V / %.2f A（%.1f W）", vmax, imax, vmax * imax));

        double umin = num(v(UCSI + "voltage_min")) / 1e6;
        double umax = num(v(UCSI + "voltage_max")) / 1e6;
        double ucur = num(v(UCSI + "current_max")) / 1e6;
        ucsiRangeVal.setText(String.format(Locale.US, "%.1f–%.1f V / %.2f A", umin, umax, ucur));

        String realType = v(QCOM + "real_type");
        String usbRealType = v(QCOM + "usb_real_type");
        qcomTypeVal.setText((realType != null ? realType : "—") + " / " + (usbRealType != null ? usbRealType : "—"));

        // Battery
        String bStatus = v(BAT + "status");
        double vbat = num(v(BAT + "voltage_now")) / 1e6;
        double ibatRaw = num(v(BAT + "current_now")) / 1e6;
        double temp = num(v(BAT + "temp")) / 10.0;
        String cap = v(BAT + "capacity");
        String cycles = v(BAT + "cycle_count");

        vbatVal.setText(String.format(Locale.US, "%.2f V", vbat));
        ibatVal.setText(String.format(Locale.US, "%.2f A（%s）", Math.abs(ibatRaw), ibatRaw < 0 ? "充入" : "放出"));
        pbatVal.setText(String.format(Locale.US, "%.2f W", vbat * Math.abs(ibatRaw)));
        capTempVal.setText((cap != null ? cap + "%" : "—") + " / " + String.format(Locale.US, "%.1f°C", temp));
        statusVal.setText(bStatus != null ? bStatus : "—");

        String soh = v(QCOM + "soh");
        sohVal.setText((soh != null ? soh + "%" : "—") + " / " + (cycles != null ? cycles : "—"));

        String auth = v(QCOM + "authentic");
        String socDec = v(QCOM + "soc_decimal");
        authVal.setText((auth != null ? ("authentic=" + auth) : "—") + " · " + (socDec != null ? ("soc_decimal=" + socDec) : "—"));

        // PPS / pd_verifed
        activePdPath = detectPdPath();
        pvPathLabel.setText(activePdPath);
        String pv = v(activePdPath);
        updateBadge(pv);
        powerMaxVal.setText(orDash(v(QCOM + "power_max")) + " W");
        quickVal.setText(orDash(v(QCOM + "quick_charge_type")));
        txVal.setText(orDash(v(QCOM + "tx_adapter")));
    }

    private void setDash(TextView... views) {
        for (TextView t : views) t.setText("—");
    }

    // ---------------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------------

    private String v(String path) {
        return snap.get(path);
    }

    private static double num(String s) {
        if (s == null) return 0;
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static int parseInt(String s, int def) {
        if (s == null) return def;
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static String orDash(String s) {
        return s == null ? "—" : s;
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int i = s.indexOf('\n');
        return i < 0 ? s : s.substring(0, i);
    }

    private static String lastLine(String s) {
        if (s == null) return "";
        String[] lines = s.trim().split("\n");
        return lines.length == 0 ? "" : lines[lines.length - 1].trim();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void log(String msg) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        logBuf.insert(0, ts + "  " + msg + "\n");
        String[] lines = logBuf.toString().split("\n");
        StringBuilder cut = new StringBuilder();
        int keep = Math.min(lines.length, 10);
        for (int i = 0; i < keep; i++) {
            cut.append(lines[i]).append('\n');
        }
        logBuf.setLength(0);
        logBuf.append(cut.toString());
        logView.setText(logBuf.toString().trim());
        logView.setTextColor(C_TEXT);
    }

    private static final class CmdResult {
        final int code;
        final String out;

        CmdResult(int code, String out) {
            this.code = code;
            this.out = out;
        }
    }
}

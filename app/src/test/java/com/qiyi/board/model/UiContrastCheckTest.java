package com.qiyi.board.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 按钮配色的真实资源回归：解析 colors.xml / drawable / styles.xml / MainActivity.java，
 * 计算「文字色 vs 实际底色」的 WCAG 对比度，并要求 ≥ 4.5。
 *
 * <p>这些用例不看注释、不看代码里写的字面色，而是按真实的资源映射推导出最终配色组合：
 * <ul>
 *   <li>普通按钮：启用 = btn_text / btn_fill；禁用 = btn_disabled_text / btn_disabled_fill；</li>
 *   <li>分析按钮：启用 = btn_primary_text / btn_primary_fill；禁用 = btn_disabled_text / btn_fill；</li>
 *   <li>停止按钮：启用 = btn_primary_text / btn_stop_fill；禁用 = btn_disabled_text / btn_disabled_fill；</li>
 *   <li>面板选中：btn_primary_text / btn_primary_fill；未选中：btn_text / btn_fill。</li>
 * </ul>
 *
 * <p>同时做轻量的源码集成检查：换边路径必须调用 syncHighlights（而不是只 updateStatus）。
 */
public class UiContrastCheckTest {

    private static final double MIN_CONTRAST = 4.5;

    private static final Pattern COLOR_DEF =
            Pattern.compile("<color\\s+name=\"([^\"]+)\">\\s*#([0-9A-Fa-f]{6,8})\\s*</color>");

    private static File projectRoot() {
        // 优先用显式指定的仓库根（纯 JVM runner 会传 -Dqiyi.project.root）。
        String explicit = System.getProperty("qiyi.project.root");
        if (explicit != null && !explicit.isEmpty()) {
            File dir = new File(explicit).getAbsoluteFile();
            File found = probeUpwards(dir);
            if (found != null) {
                return found;
            }
            throw new IllegalStateException("qiyi.project.root 下找不到 app/src/main/res：" + dir);
        }
        // Gradle 路径下测试工作目录就是模块目录（app/），沿 user.dir 向上找即可。
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        File found = probeUpwards(dir);
        if (found != null) {
            return found;
        }
        // 兜底：从本类所在 classes 目录向上找（源码树内运行时可命中）。
        try {
            File code = new File(UiContrastCheckTest.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).getAbsoluteFile();
            found = probeUpwards(code);
            if (found != null) {
                return found;
            }
        } catch (Exception e) {
            // 落到下面统一报错
        }
        throw new IllegalStateException("找不到仓库根（含 app/src/main/res）：user.dir=" + dir
                + "，classes=" + UiContrastCheckTest.class.getProtectionDomain()
                        .getCodeSource().getLocation()
                + "；可用 -Dqiyi.project.root=<仓库根> 指定");
    }

    private static File probeUpwards(File start) {
        File dir = start;
        for (int i = 0; i < 8 && dir != null; i++) {
            if (new File(dir, "app/src/main/res/values/colors.xml").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return null;
    }

    private static File main(String relative) {
        return new File(projectRoot(), "app/src/main/" + relative);
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private Map<String, Integer> colors() throws IOException {
        String xml = read(main("res/values/colors.xml"));
        Map<String, Integer> map = new HashMap<>();
        Matcher m = COLOR_DEF.matcher(xml);
        while (m.find()) {
            String hex = m.group(2);
            if (hex.length() == 6) {
                hex = "FF" + hex;
            }
            map.put(m.group(1), (int) Long.parseLong(hex, 16));
        }
        return map;
    }

    private int color(Map<String, Integer> colors, String name) {
        Integer value = colors.get(name);
        assertNotNull("colors.xml 缺少颜色 " + name, value);
        return value;
    }

    /**
     * 取出指定方法体的源码，并**剥掉注释**。
     *
     * <p>断言必须在去注释后的真实代码上做：否则一句注释就能让 contains 通过，
     * 检查等于没做。
     */
    private String methodBodyNoComments(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("找不到方法：" + signature, start >= 0);
        int end = source.indexOf("\n    }", start);
        assertTrue("方法体未闭合：" + signature, end > start);
        return stripComments(source.substring(start, end));
    }

    /** 去掉 // 行注释与块注释，保留真实语句。 */
    private String stripComments(String code) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < code.length()) {
            if (code.startsWith("//", i)) {
                int nl = code.indexOf('\n', i);
                i = nl < 0 ? code.length() : nl;
            } else if (code.startsWith("/*", i)) {
                int close = code.indexOf("*/", i + 2);
                i = close < 0 ? code.length() : close + 2;
            } else if (code.charAt(i) == '"') {
                // 字符串字面量整体保留，避免把里面的 // 误当注释
                int j = i + 1;
                while (j < code.length() && code.charAt(j) != '"') {
                    j += code.charAt(j) == '\\' ? 2 : 1;
                }
                sb.append(code, i, Math.min(j + 1, code.length()));
                i = j + 1;
            } else {
                sb.append(code.charAt(i));
                i++;
            }
        }
        return sb.toString();
    }

    /** 从 drawable 里取某个 state 分支引用的颜色名；state 用 android:state_enabled="false" 之类标记。 */
    private String drawableColor(String drawableName, String stateMarker) throws IOException {
        String xml = read(main("res/drawable/" + drawableName + ".xml"));
        // 先找到 state 分支，再取该分支里的 solid 颜色引用
        int idx = stateMarker == null ? 0 : xml.indexOf(stateMarker);
        if (stateMarker != null) {
            assertTrue(drawableName + " 缺少状态分支 " + stateMarker, idx >= 0);
        }
        int end = xml.indexOf("</item>", idx);
        String block = xml.substring(idx, end < 0 ? xml.length() : end);
        Matcher m = Pattern.compile("android:color=\"@color/([a-zA-Z0-9_]+)\"").matcher(block);
        assertTrue(drawableName + " 的 " + stateMarker + " 分支没有颜色引用", m.find());
        return m.group(1);
    }

    /** 取 selector 里某个状态对应的文字色引用名。 */
    private String selectorTextColor(String selectorName, String stateMarker) throws IOException {
        String xml = read(main("res/color/" + selectorName + ".xml"));
        int idx = stateMarker == null ? xml.lastIndexOf("<item") : xml.indexOf(stateMarker);
        assertTrue(selectorName + " 缺少分支 " + stateMarker, idx >= 0);
        Matcher m = Pattern.compile("android:color=\"@color/([a-zA-Z0-9_]+)\"").matcher(xml);
        int last = -1;
        String found = null;
        while (m.find()) {
            if (m.start() == idx || (stateMarker == null && m.start() > last)) {
                found = m.group(1);
                if (stateMarker != null) {
                    return found;
                }
            }
            if (m.start() > idx && stateMarker != null) {
                return m.group(1);
            }
            last = m.start();
        }
        assertNotNull(selectorName + " 未能解析出颜色", found);
        return found;
    }

    private static double relativeLuminance(int argb) {
        double r = channel((argb >> 16) & 0xFF);
        double g = channel((argb >> 8) & 0xFF);
        double b = channel(argb & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    static double contrastRatio(int fg, int bg) {
        double l1 = relativeLuminance(fg);
        double l2 = relativeLuminance(bg);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    private void assertContrast(String label, Map<String, Integer> colors,
            String fgName, String bgName) {
        int fg = color(colors, fgName);
        int bg = color(colors, bgName);
        double ratio = contrastRatio(fg, bg);
        if (ratio < MIN_CONTRAST) {
            fail(String.format("%s 对比度不足：%s(#%06X) vs %s(#%06X) = %.2f < %.1f",
                    label, fgName, fg & 0xFFFFFF, bgName, bg & 0xFFFFFF, ratio, MIN_CONTRAST));
        }
    }

    @Test
    public void 普通按钮启用与禁用配色对比度达标() throws IOException {
        Map<String, Integer> colors = colors();
        String enabledText = selectorTextColor("btn_text_selector", null);
        String disabledText = selectorTextColor("btn_text_selector", "state_enabled=\"false\"");

        assertContrast("普通按钮启用态", colors, enabledText,
                drawableColor("bg_button", "state_pressed"));
        assertContrast("普通按钮禁用态", colors, disabledText,
                drawableColor("bg_button", "state_enabled=\"false\""));
    }

    @Test
    public void 分析与停止按钮启用禁用配色对比度达标() throws IOException {
        Map<String, Integer> colors = colors();
        // 直接从 styles.xml 反查每个 style 真实使用的 selector，避免测试与实现脱节
        String primarySelector = styleTextColorSelector("QiYiButton.Primary");
        String stopSelector = styleTextColorSelector("QiYiButton.Stop");

        String primaryText = selectorTextColor(primarySelector, null);
        String primaryDisabled = selectorTextColor(primarySelector, "state_enabled=\"false\"");
        String stopText = selectorTextColor(stopSelector, null);
        String stopDisabled = selectorTextColor(stopSelector, "state_enabled=\"false\"");

        // 分析：暖金底深棕字；禁用深灰底浅灰字。pressed 是最暗面，一并核证
        assertContrast("分析按钮启用态", colors, primaryText,
                drawableColor("bg_button_primary", "state_pressed"));
        assertContrast("分析按钮启用态(常态底)", colors, primaryText, "btn_primary_fill");
        assertContrast("分析按钮禁用态", colors, primaryDisabled,
                drawableColor("bg_button_primary", "state_enabled=\"false\""));

        // 停止：白字配红底（含最暗 pressed），禁用浅灰字配深灰底
        assertContrast("停止按钮启用态", colors, stopText,
                drawableColor("bg_button_stop", "state_pressed"));
        assertContrast("停止按钮启用态(常态底)", colors, stopText, "btn_stop_fill");
        assertContrast("停止按钮禁用态", colors, stopDisabled,
                drawableColor("bg_button_stop", "state_enabled=\"false\""));
    }

    /** 从 styles.xml 里取某个 style 用的 android:textColor selector 名。 */
    private String styleTextColorSelector(String styleName) throws IOException {
        String xml = read(main("res/values/styles.xml"));
        int start = xml.indexOf("name=\"" + styleName + "\"");
        assertTrue("styles.xml 缺少 " + styleName, start >= 0);
        int end = xml.indexOf("</style>", start);
        Matcher m = Pattern.compile("android:textColor\">@color/([a-zA-Z0-9_]+)<")
                .matcher(xml.substring(start, end));
        assertTrue(styleName + " 未指向 color selector", m.find());
        return m.group(1);
    }

    /** 停止按钮启用态底色：drawable 最后一个 item（无 state 的默认分支）的 solid。 */
    private String stopEnabledFill(Map<String, Integer> colors) throws IOException {
        String xml = read(main("res/drawable/bg_button_stop.xml"));
        Matcher m = Pattern.compile("android:color=\"@color/([a-zA-Z0-9_]+)\"")
                .matcher(xml.substring(xml.lastIndexOf("<item")));
        assertTrue("停止按钮缺少启用态底色", m.find());
        return m.group(1);
    }

    @Test
    public void 设置对话框深色底与动态文字配色对比度达标() throws IOException {
        Map<String, Integer> colors = colors();
        // 对话框容器底色固定为 panel_bg，动态文字都按它配色
        assertContrast("设置分组标题", colors, "gold_text", "panel_bg");
        assertContrast("设置正文/输入框文字", colors, "cream_text", "panel_bg");
        assertContrast("设置弹窗标题栏", colors, "gold_text", "panel_bg");
        assertContrast("设置底部按钮文字", colors, "cream_text", "panel_bg");
        assertContrast("Tab 选中文字", colors, "gold_text", "panel_bg");
    }

    /**
     * 弹窗配色不能只靠 colorSurface 推断：标题条/按钮栏走 windowBackground /
     * colorBackground，这里核证主题里真的钉了深木底，且代码显式接管了真实视图。
     */
    @Test
    public void 弹窗标题栏与按钮栏显式深底且不依赖colorSurface() throws IOException {
        String theme = read(main("res/values/themes.xml"));
        int start = theme.indexOf("Theme.QiYi.Dialog");
        assertTrue("缺少 Theme.QiYi.Dialog", start >= 0);
        String dialogTheme = theme.substring(start);
        for (String key : new String[]{"android:windowBackground", "android:colorBackground",
                "colorBackgroundFloating"}) {
            assertTrue("对话框主题必须钉住 " + key, dialogTheme.contains(key));
        }
        assertTrue("对话框主题底色应为 panel_bg", dialogTheme.contains("@color/panel_bg"));

        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String chrome = methodBodyNoComments(source, "private void styleDialogChrome(");
        assertTrue("必须给标题上色", chrome.contains("alertTitle") || chrome.contains("android.R.id.title"));
        assertTrue("必须给按钮上色",
                chrome.contains("android.R.id.button1") && chrome.contains("android.R.id.button2"));
        assertTrue("标题/按钮区必须显式设背景", chrome.contains("setBackgroundColor("));

        String dialog = methodBodyNoComments(source, "private void showSettingsDialog()");
        assertTrue("dialog 动态视图需用 themed context", dialog.contains("alert.getContext()"));
        assertTrue("TabLayout 必须显式设背景色",
                dialog.contains("modeTabs.setBackgroundColor("));
        assertTrue("显示后要接管真实标题/按钮", dialog.contains("styleDialogChrome(alert)"));
    }

    @Test
    public void 面板选中与未选中配色对比度达标() throws IOException {
        Map<String, Integer> colors = colors();
        // 选中：暖金底 + 深棕字（MainActivity 里 active ? btn_primary_text : btn_text）
        assertContrast("面板选中态", colors, "btn_primary_text",
                drawableColor("bg_button_selected", "@color/btn_primary_fill"));
        assertContrast("面板未选中态", colors, "btn_text",
                drawableColor("bg_button", "state_pressed"));
    }

    @Test
    public void 传统桌面文字对比度达标() throws IOException {
        Map<String, Integer> colors = colors();
        assertContrast("桌面标题", colors, "gold_text", "wood_dark");
        assertContrast("状态行文字", colors, "cream_text", "wood_dark");
        assertContrast("棋盘木框金边", colors, "gold_line", "wood_mid");
        assertContrast("日间标题", colors, "day_ink", "table_felt");
        assertContrast("日间摘要", colors, "btn_primary_fill", "day_card");
        assertContrast("夜间标题", colors, "night_ink", "night_felt");
        assertContrast("夜间摘要", colors, "night_accent", "panel_bg");
        assertContrast("夜间连续", colors, "night_accent", "night_action");
        assertContrast("夜间分析", colors, "night_felt", "night_accent");
    }

    @Test
    public void 面板文字色随选中态切换且清掉主题tint() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        assertTrue("选中态必须切到主操作字色",
                source.contains("active ? R.color.btn_primary_text : R.color.btn_text"));
        assertTrue("程序化按钮必须清掉主题 backgroundTint",
                source.contains("setBackgroundTintList(null)"));
    }

    @Test
    public void 换边路径必须同步棋盘高亮() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        int start = source.indexOf("private void onSwapSide()");
        assertTrue("找不到 onSwapSide", start >= 0);
        int end = source.indexOf("\n    }", start);
        String method = source.substring(start, end);
        assertTrue("onSwapSide 清掉选择态后必须调用 syncHighlights()",
                method.contains("syncHighlights()"));
        assertTrue("换边后仍要清箭头与作废搜索",
                method.contains("arrows.clear()") && method.contains("stopRunningSearch()"));
    }

    @Test
    public void 清空与重置路径同样同步高亮() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        // onClear 的确认回调与 onReset 都必须走到带 syncHighlights 的收尾
        assertTrue("onReset 必须走 onBoardEdited()", source.contains("private void onReset()")
                && source.substring(source.indexOf("private void onReset()")).contains("onBoardEdited()"));
        assertTrue("清空回调必须走 onBoardEdited()",
                source.contains("private void onClear()")
                        && source.substring(source.indexOf("private void onClear()"))
                                .contains("onBoardEdited()"));
    }

    @Test
    public void 传统桌面布局不常驻调试控件() throws IOException {
        String layout = read(main("res/layout/activity_main.xml"));
        // 常驻桌面必须有的元素
        assertTrue("缺少标题", layout.contains("@+id/text_title"));
        assertTrue("缺少右上设置按钮", layout.contains("@+id/btn_settings"));
        assertTrue("缺少齿轮 vector", layout.contains("ic_settings_gear"));
        assertTrue("缺少木框棋盘容器", layout.contains("@+id/board_frame"));
        assertTrue("缺少常用操作行（撤销/摆棋/分析）",
                layout.contains("@+id/btn_undo") && layout.contains("@+id/btn_palette_toggle")
                        && layout.contains("@+id/btn_analyze"));
        assertTrue("素材栏默认收起",
                layout.matches("(?s).*@\\+id/scroll_palette.*?visibility=\"gone\".*"));
        // 棋种单选必须收进设置（桌面上不占位：0dp + gone）
        assertTrue("棋种单选应隐藏且不占位",
                layout.matches("(?s).*@\\+id/group_kind[^>]*layout_height=\"0dp\"[^>]*visibility=\"gone\".*")
                        || layout.matches("(?s).*@\\+id/group_kind[^>]*visibility=\"gone\"[^>]*layout_height=\"0dp\".*"));
    }

    @Test
    public void 设置对话框收纳原有能力且可滚动() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        int start = source.indexOf("private void showSettingsDialog()");
        assertTrue("找不到 showSettingsDialog", start >= 0);
        int end = source.indexOf("\n    }", source.indexOf("private Button settingsButton("));
        String dialog = source.substring(start, end);
        // 原有 handler 必须复用，能力不丢（FEN 输入/导入/导出已按需求整块移除）
        for (String handler : new String[]{"onSwapSide()", "onReset()", "onClear()"}) {
            assertTrue("设置里必须复用 " + handler, dialog.contains(handler));
        }
        assertFalse("单棋种应用不应再有棋种切换入口", dialog.contains("switchKind("));
        assertTrue("设置必须可滚动（字体放大/键盘弹出）", dialog.contains("ScrollView"));
        assertTrue("搜索参数必须仍在设置里", dialog.contains("SearchSettings.validate("));
        // 引擎信息块已按需求移除：设置页底部不再常驻引擎说明小字
        assertFalse("设置页不应再渲染引擎信息块", dialog.contains("engineSummary()"));
    }

    /** 引擎说明小字：主界面与设置页都不再常驻，只保留分析时的报错对话框。 */
    @Test
    public void 引擎小字已从主界面与设置页移除() throws IOException {
        String layout = read(main("res/layout/activity_main.xml"));
        assertTrue("text_engine 必须默认 gone",
                layout.matches("(?s).*@\\+id/text_engine[^>]*visibility=\"gone\".*"));

        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String dialog = methodBodyNoComments(source, "private void showSettingsDialog()");
        assertFalse("设置页不得再渲染引擎信息块", dialog.contains("engineSummary()"));
        assertFalse("引擎摘要方法应一并移除", source.contains("private String engineSummary()"));

        // 但「分析」时的不可用说明必须保留：这是用户唯一能看到原因的地方。
        // 入口现在只做分派（手动那一轮 = startSearch(true)），说明在真正的搜索编排里 —— 
        // 两段都要查，缺一段就等于入口没有不可用说明。
        String analyze = methodBodyNoComments(source, "private void onAnalyze()");
        String single = methodBodyNoComments(source, "private void startSearch(boolean manual)");
        assertTrue("单次分析不能自动开启跟随", single.contains("startSearch(manual, false)"));
        String search = methodBodyNoComments(source, "private void startSearch(boolean manual, boolean continuous)");
        assertTrue("连续分析必须显式开启", search.contains("follow.startManual(position, continuous &&"));
        assertTrue("「分析」入口必须走到真正的搜索编排", analyze.contains("startSearch(true)"));
        assertTrue("分析时仍要说明引擎不可用原因",
                search.contains("unavailableReason()"));
    }

    /** 局面（FEN）的输入 / 导入 / 导出必须从设置里整块消失，内部编码引擎不受影响。 */
    @Test
    public void 设置里不再有局面FEN入口() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String dialog = methodBodyNoComments(source, "private void showSettingsDialog()");

        assertFalse("设置里不得再有 FEN 分组标题", dialog.contains("局面（FEN）"));
        assertFalse("设置里不得再有导入 FEN", dialog.contains("导入 FEN"));
        assertFalse("设置里不得再有导出 FEN", dialog.contains("导出 FEN"));
        assertFalse("设置里不得再有 FEN 输入框", dialog.contains("fenInput"));
        assertFalse("FEN 导入 handler 应一并移除", source.contains("onLoadFen()"));
        assertFalse("FEN 导出 handler 应一并移除", source.contains("onExportFen()"));

        // 布局里也不该留下 FEN 控件
        String layout = read(main("res/layout/activity_main.xml"));
        assertFalse("布局不得再有 edit_fen", layout.contains("@+id/edit_fen"));
        assertFalse("布局不得再有 panel_fen", layout.contains("@+id/panel_fen"));
        assertFalse("布局不得再有 btn_fen_load", layout.contains("@+id/btn_fen_load"));
        assertFalse("布局不得再有 btn_fen_copy", layout.contains("@+id/btn_fen_copy"));

        // 但内部 FEN 编码引擎必须保留：持久化与引擎局面文本仍在用它
        assertTrue("持久化仍应使用 Fen 编码", source.contains("Fen.encode(xiangqi)"));
        assertTrue("恢复状态仍应使用 Fen 解码", source.contains("Fen.decodeInto("));
    }

    /** 有禁手改名与轮次文案：设置里的字面字符串必须与需求一致。 */
    @Test
    public void 设置文案按需求改名() throws IOException {
        String strings = read(main("res/values/strings.xml"));
        assertTrue("规则名应为「有禁手」", strings.contains(">有禁手<"));
        assertFalse("不应再出现「有禁手 (连珠)」", strings.contains("有禁手 (连珠)"));

        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        assertTrue("轮次入口应叫「切换轮次」", source.contains("R.string.action_switch_side"));
        assertFalse("不应再有「轮到谁」字面量", source.contains("\"轮到谁\""));
        assertTrue("文案资源里应有切换轮次", strings.contains("name=\"action_switch_side\""));
    }

    /**
     * 规则 label 来自 {@link GomokuRule} 枚举（用于标题 / 当前规则 / toast），
     * 不在 strings.xml 里 —— 只查资源会漏掉它，因此必须直接断言枚举值。
     */
    @Test
    public void 规则枚举label本身就是改后的文案() {
        assertEquals("有禁手", GomokuRule.RENJU.label());
        assertEquals("无禁手", GomokuRule.FREESTYLE.label());
        assertFalse("规则 label 不应再带「(连珠)」",
                GomokuRule.RENJU.label().contains("连珠"));

        // 源码层面也不该再保留旧 label 字面量
        try {
            String source = read(main("java/com/qiyi/board/model/GomokuRule.java"));
            assertFalse("GomokuRule 不应再有旧 label 字面量",
                    source.contains("\"有禁手 (连珠)\""));
        } catch (IOException e) {
            fail("读取 GomokuRule.java 失败：" + e.getMessage());
        }
    }

    /** 提示接线：缓存 + 在局面变化处刷新，且不得在绘制里做判定。 */
    @Test
    public void 主题提示接线与缓存约定() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String view = read(main("java/com/qiyi/board/view/BoardView.java"));
        String interaction = read(main("java/com/qiyi/board/model/XiangqiInteraction.java"));

        assertTrue("MainActivity 必须刷新提示缓存", source.contains("refreshHints()"));
        assertTrue("必须把提示交给视图", source.contains("setHints("));
        assertTrue("将军要单独提示", source.contains("将军"));
        assertTrue("视图必须支持 setHints", view.contains("public void setHints(XiangqiHint"));
        assertTrue("视图必须画提示标记", view.contains("drawHintMarks("));
        assertTrue("交互层必须提供缓存刷新入口", interaction.contains("public void refreshHints()"));
        assertTrue("交互层必须有缓存字段", interaction.contains("private XiangqiHint hints"));
        assertFalse("绘制路径不得每帧穷举着法",
                view.contains("isValidMove(") || view.contains("XiangqiRules."));
    }

    /** 引擎小字：布局里默认隐藏，正常可用时由代码保持隐藏。 */
    @Test
    public void 引擎小字默认隐藏且正常时不显示() throws IOException {
        String layout = read(main("res/layout/activity_main.xml"));
        assertTrue("text_engine 必须默认 gone",
                layout.matches("(?s).*@\\+id/text_engine[^>]*visibility=\"gone\".*"));
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String update = methodBodyNoComments(source, "private void updateEngineText()");
        assertTrue("引擎可用时必须隐藏小字", update.contains("showEngineNotice(null)"));
    }

    @Test
    public void 素材栏可展开收起且切种清预选() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        assertTrue("需要展开/收起素材栏",
                source.contains("private void togglePalette()")
                        && source.contains("R.id.scroll_palette"));
        int start = source.indexOf("private void switchKind(");
        int end = source.indexOf("\n    }", start);
        String switchKind = source.substring(start, end);
        assertTrue("切种必须清掉待落子预选", switchKind.contains("clearBoardSelection()"));
    }

    @Test
    public void 主操作按钮在搜索中变为停止() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String body = methodBodyNoComments(source, "private void onPrimaryAction()");
        assertTrue("搜索中应执行停止", body.contains("onStopSearch()"));
        assertTrue("空闲时应执行分析", body.contains("onAnalyze()"));
        assertTrue("主按钮文案需随状态切换",
                source.contains("R.string.action_stop") && source.contains("R.string.action_analyze"));
    }

    @Test
    public void 五子棋规则UI接线按合同() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));

        // 恢复状态：先按持久化开局模式恢复，再交给 OpeningFlow
        String restore = methodBodyNoComments(source, "private void restoreState()");
        assertTrue("restoreState 必须恢复规则", restore.contains("setRule("));
        assertTrue("恢复规则应使用持久化的开局模式", restore.contains("openingModeName()"));
        assertTrue("恢复开局模式要走回落默认的解析", restore.contains("openingModeFromName("));

        // 切换开局模式：停搜索、清预选、清箭头、存模式、刷标题
        String apply = methodBodyNoComments(source, "private void applyOpeningModeNow(");
        assertTrue("切换开局要停搜索", apply.contains("stopRunningSearch()"));
        assertTrue("切换开局要清预选", apply.contains("clearPending()"));
        assertTrue("切换开局要清箭头", apply.contains("arrows.clear()"));
        assertTrue("切换开局后要把新盘面和模式一起持久化",
                apply.indexOf("persistBoard();") > apply.indexOf("restartOpening()"));
        String snapshot = methodBodyNoComments(source, "private void persistBoard()");
        assertTrue("模式与棋盘须在同一快照落盘", snapshot.contains("snapshot.saveOpeningModeName(openingMode.name())")
                && snapshot.contains("snapshot.saveGomokuCells(") && snapshot.contains("snapshot.saveOpeningState(")
                && snapshot.indexOf("snapshot.apply();") > snapshot.indexOf("snapshot.saveOpeningState("));
        assertTrue("切换开局要刷新标题", apply.contains("updateTitle()"));
        assertTrue("只有带开局流程的模式才重置盘面",
                apply.contains("mode.hasOpening()") && apply.contains("restartOpening()"));

        // 标题标注开局模式
        String title = methodBodyNoComments(source, "private void updateTitle()");
        assertTrue("五子棋标题必须带开局模式", title.contains("table_title_rule_format"));
        assertTrue("标题取开局模式文案", title.contains("openingMode.label()"));

        // 禁手：toast 原因、同步高亮、不收尾（onBoardChanged 是盘面变化的唯一收尾入口）、不换手
        String tap = methodBodyNoComments(source, "public void onPointTapped(");
        assertTrue("必须识别 FORBIDDEN", tap.contains("GomokuPlacement.Result.Kind.FORBIDDEN"));
        assertTrue("禁手要提示原因", tap.contains("forbiddenReason()"));
        int forbiddenAt = tap.indexOf("FORBIDDEN");
        int editedAt = tap.indexOf("onBoardChanged(", forbiddenAt);
        assertTrue("禁手分支之后才允许收尾", forbiddenAt >= 0 && editedAt > forbiddenAt);
        String forbiddenBranch = tap.substring(forbiddenAt, tap.indexOf("return;", forbiddenAt));
        assertTrue("禁手分支不得落盘", !forbiddenBranch.contains("onBoardChanged("));
        assertTrue("禁手分支必须同步高亮", forbiddenBranch.contains("syncHighlights()"));

        // 持久化：规则名随盘面一起保存
        String persist = methodBodyNoComments(source, "private void persistBoard()");
        assertTrue("persistBoard 要存规则名", persist.contains("saveGomokuRuleName("));
        assertTrue("persistBoard 要存开局模式", persist.contains("saveOpeningModeName("));
    }

    @Test
    public void 规则文案与提示齐全() throws IOException {
        String strings = read(main("res/values/strings.xml"));
        // 双按钮交互保留，因此「无禁手」文案也保留，只是「有禁手」去掉了「(连珠)」
        for (String key : new String[]{"rule_freestyle", "rule_renju", "rule_hint_renju",
                "settings_rule", "rule_forbidden_generic"}) {
            assertTrue("缺少文案 " + key, strings.contains("name=\"" + key + "\""));
        }
        assertTrue("无禁手文案保留", strings.contains("无禁手"));
        assertTrue("有禁手文案按约定", strings.contains("有禁手"));
        assertFalse("不应再出现「有禁手 (连珠)」", strings.contains("有禁手 (连珠)"));
        assertTrue("禁手提示需覆盖三三四四长连",
                strings.contains("三三") && strings.contains("四四") && strings.contains("长连"));
        assertTrue("需说明白方无禁手", strings.contains("白方无禁手"));
        assertTrue("需说明自由开局不做比赛交换", strings.contains("自由开局") && strings.contains("比赛交换"));
    }

    @Test
    public void 开局模式入口齐全且带说明() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String picker = methodBodyNoComments(source, "private void showOpeningPicker()");
        assertTrue("开局用一个列表列出全部模式",
                picker.contains("OpeningMode.values()") && picker.contains("applyOpeningMode("));
        assertTrue("塔拉山口要能选单打/十打", source.contains("chooseSingleFifth()")
                && source.contains("chooseTenFifth()"));
        assertTrue("索索夫要能声明打点数", source.contains("declareFifthCount("));
        assertTrue("开局撤销要回退状态机", source.contains("hasOpeningUndo()")
                && source.contains("openingFlow.undo()"));
        String change = methodBodyNoComments(source, "private void onBoardChanged(");
        assertFalse("第6手须让棋盘先撤销而非丢弃开局快照", change.contains("discardOpeningHistory()"));
        String undo = methodBodyNoComments(source, "private void onUndo()");
        assertTrue("普通落子退到开局边界后须重新交接", undo.contains("openingFlow.hasOpeningUndo()")
                && undo.contains("openingFlow.openingInProgress()") && undo.contains("gomoku.undo()"));
        assertTrue("带开局流程时要能重新开局", source.contains("restartOpening()"));
    }

    @Test
    public void 状态行按真实模式出短句() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String status = methodBodyNoComments(source, "private void updateStatus()");
        String mode = methodBodyNoComments(source, "private String modeText()");
        String hint = methodBodyNoComments(source, "private String stepHint()");

        // 状态行只说轮到谁，不再拼接棋种、模式和操作提示
        assertTrue("updateStatus 不应再引用 currentKind.label()",
                !status.contains("currentKind.label()"));
        assertFalse("状态行不再拼接工具模式", status.contains("modeText()"));
        assertFalse("状态行不再拼接操作提示", status.contains("stepHint()"));
        assertTrue("连五提示应压缩为短句", status.contains("已经连成五子"));

        // 模式短语必须区分象棋的移动/摆棋与五子的自动取色
        assertTrue("象棋需区分移动与摆棋", mode.contains("移动棋子") && mode.contains("hasPalette()"));
        assertTrue("五子棋颜色必须取自行棋方", mode.contains("nextPiece()"));
        assertTrue("擦除模式要单独说", mode.contains("擦除"));

        // 进度短句不能再返回那句长引导语，也不能写成整段说明
        assertTrue("空闲时进度应返回空串", hint.contains("return \"\""));
        assertTrue("选中提示要短", hint.contains("点目标移动"));
        assertTrue("旧长句必须消失", !hint.contains("点一下选中，再点一下确认"));
    }

    @Test
    public void 引擎提示正常隐藏异常才显示() throws IOException {
        String source = read(main("java/com/qiyi/board/MainActivity.java"));
        String helper = methodBodyNoComments(source, "private void showEngineNotice(");
        String update = methodBodyNoComments(source, "private void updateEngineText()");
        String prepare = methodBodyNoComments(source, "private void prepareEngines()");

        // helper 是唯一显示出口：null 隐藏、非 null 显示
        assertTrue("helper 需要隐藏分支", helper.contains("View.GONE"));
        assertTrue("helper 需要显示分支", helper.contains("View.VISIBLE"));
        assertTrue("helper 必须按 text==null 判定", helper.contains("text == null"));

        // updateEngineText 走 helper，而不是自己 setText
        assertTrue("可用时应隐藏", update.contains("showEngineNotice(null)"));
        assertTrue("不可用时应显示原因", update.contains("showEngineNotice("));
        assertTrue("updateEngineText 不得直接写 engineText",
                !update.contains("engineText.setText"));

        // 准备中/失败同样走 helper
        assertTrue("准备中应显示提示", prepare.contains("showEngineNotice(\"正在准备引擎数据"));
        assertTrue("失败应显示原因", prepare.contains("引擎数据准备失败"));
        assertTrue("prepareEngines 不得直接写 engineText",
                !prepare.contains("engineText.setText"));
        assertTrue("安装完成仍要刷新一次状态", prepare.contains("updateEngineText()"));
    }

    @Test
    public void 引擎提示布局默认隐藏() throws IOException {
        String layout = read(main("res/layout/activity_main.xml"));
        assertTrue("text_engine 必须默认 gone，避免常驻占行",
                layout.matches("(?s).*@\\+id/text_engine[^>]*visibility=\"gone\".*"));
    }
}

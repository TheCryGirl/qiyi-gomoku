package com.qiyi.board.model;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/**
 * 开局强制决定弹窗的 UI 契约：交换、Swap2 选色、单打/十打、声明打点数都必须给出可用的
 * 「继续撤销」入口（只有存在开局撤销栈时）；这些阶段不能靠返回键或空白处点掉弹窗逃过必选。
 * Swap2 的「返回棋盘分析」是一项独立出口，始终保留，并且状态行能把它重新打开。
 *
 * <p>只读解析 {@code MainActivity.java} 的真实代码，不看注释。
 */
public class OpeningChoiceDialogContractTest {

    @Test
    public void 强制决定弹窗提供继续撤销且始终不可取消() throws IOException {
        String source = source();
        String helper = method(source, "private AlertDialog.Builder forcedOpeningDialog(");
        assertTrue("必须识别开局撤销栈", helper.contains("openingFlow.hasOpeningUndo()"));
        assertTrue("无栈时不允许取消弹窗", helper.contains("setCancelable(false)"));
        assertTrue("有栈时提供撤销入口", helper.contains("继续撤销"));
        assertTrue("入口要回到开局撤销", helper.contains("onUndo()"));
        assertTrue("继续撤销必须挂在撤销栈判断下",
                helper.matches("(?s).*if \\(openingFlow\\.hasOpeningUndo\\(\\)\\)[^{]*\\{[^}]*继续撤销.*"));
    }

    @Test
    public void 每个强制阶段都收口到统一弹窗() throws IOException {
        String maybe = method(source(), "private void maybeShowOpeningChoice(");
        for (String phase : new String[]{"case SWAP3:", "case T_SWAP1:", "case T_SWAP5:",
                "case SO_SWAP1:", "case SO_SWAP2:", "case T_CHOOSE_FIFTH:", "case SO_DECLARE:"}) {
            assertTrue(phase + " 阶段仍要弹出必选", maybe.contains(phase));
        }
        assertTrue("交换、单打/十打、声明共用统一入口", count(maybe, "forcedOpeningDialog(") >= 3);
        assertFalse("强制阶段不能再自己 new 弹窗", maybe.contains("new AlertDialog.Builder"));
    }

    @Test
    public void Swap2返回分析始终保留且弹窗可重新打开() throws IOException {
        String source = source();
        String swap2 = method(source, "private void showSwap2ColorChoice(");
        assertTrue("Swap2 选色要走统一弹窗", swap2.contains("forcedOpeningDialog("));
        assertTrue("分析出口始终保留（不受撤销栈影响）",
                swap2.contains("setNegativeButton(\"返回棋盘分析\", null)"));
        assertFalse("分析出口不能被撤销栈判断包住",
                swap2.matches("(?s).*if \\(openingFlow\\.hasOpeningUndo\\(\\)\\)[^{]*\\{[^}]*返回棋盘分析.*"));

        // 不选色也能回到分析的前提：状态行能把弹窗重新打开，走子仍被开局流程拒绝。
        String status = segment(source, "statusText.setOnClickListener(", "});");
        assertTrue("状态行要能重新打开选色弹窗",
                status.contains("isSwap2ColorChoice()") && status.contains("maybeShowOpeningChoice()"));
    }

    private static String source() throws IOException {
        return new String(Files.readAllBytes(mainSource().toPath()), StandardCharsets.UTF_8);
    }

    /** 定位仓库里的 MainActivity.java：优先用 runner 传入的仓库根，兜底沿当前目录向上找。 */
    private static File mainSource() {
        String explicit = System.getProperty("qiyi.project.root");
        File start = new File(explicit != null && !explicit.isEmpty()
                ? explicit : System.getProperty("user.dir", ".")).getAbsoluteFile();
        File dir = start;
        for (int i = 0; i < 8 && dir != null; i++) {
            File file = new File(dir, "app/src/main/java/com/qiyi/board/MainActivity.java");
            if (file.isFile()) {
                return file;
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("找不到 MainActivity.java，起点：" + start);
    }

    /** 方法源码；与工程里既有的 UI 契约测试同一口径，剥掉注释后断言。 */
    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("找不到方法：" + signature, start >= 0);
        int end = source.indexOf("\n    }", start);
        assertTrue("方法体未闭合：" + signature, end > start);
        return stripComments(source.substring(start, end));
    }

    /** 取从 signature 起、到首个 end 标记（含）为止的源码片段，用于匿名回调这类没有方法名的地方。 */
    private static String segment(String source, String signature, String end) {
        int start = source.indexOf(signature);
        assertTrue("找不到片段：" + signature, start >= 0);
        int stop = source.indexOf(end, start);
        assertTrue("片段未闭合：" + signature, stop > start);
        return stripComments(source.substring(start, stop + end.length()));
    }

    private static String stripComments(String code) {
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

    private static int count(String text, String needle) {
        Matcher m = Pattern.compile(Pattern.quote(needle)).matcher(text);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }
}

package com.qiyi.board.view;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 视图侧的源码守卫：翻转必须只是「换映射 + 重绘」，不允许出现整体 canvas 旋转、
 * 也不允许视图自己再算一套版面（那样绘制与命中就会各算各的）。
 *
 * <p>这些断言读的是真实源码文件，不依赖注释或命名习惯。
 */
public class BoardViewFlipSourceTest {

    private static File viewDir() {
        String explicit = System.getProperty("qiyi.project.root");
        String[] bases = explicit != null && !explicit.isEmpty()
                ? new String[]{explicit}
                : new String[]{System.getProperty("user.dir", ".")};
        for (String base : bases) {
            File dir = new File(base).getAbsoluteFile();
            for (int i = 0; i < 6 && dir != null; i++, dir = dir.getParentFile()) {
                File candidate = new File(dir, "app/src/main/java/com/qiyi/board/view");
                if (candidate.isDirectory()) {
                    return candidate;
                }
            }
        }
        fail("找不到 app/src/main/java/com/qiyi/board/view（qiyi.project.root=" + explicit + "）");
        return null;
    }

    private static String read(String name) throws IOException {
        File f = new File(viewDir(), name);
        assertTrue("缺少源码：" + f, f.isFile());
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /** 取出方法体（按花括号配对，允许方法体内含 if 等嵌套块）。 */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到方法：" + signature, start >= 0);
        int open = source.indexOf('{', start + signature.length());
        assertTrue("方法没有方法体：" + signature, open > 0);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open + 1, i);
                }
            }
        }
        fail("方法体没有闭合：" + signature);
        return null;
    }

    @Test
    public void boardViewExposesFlipApi() throws IOException {
        String src = read("BoardView.java");
        assertTrue("缺少 setFlipped(boolean)", src.contains("public void setFlipped(boolean"));
        assertTrue("缺少 isFlipped()", src.contains("public boolean isFlipped()"));
    }

    /** setFlipped 只能改状态并重绘：不碰棋盘数据、标注、提示，也不触发搜索。 */
    @Test
    public void setFlippedOnlyInvalidates() throws IOException {
        String src = read("BoardView.java");
        String body = methodBody(src, "public void setFlipped(boolean flipped)");
        assertTrue("setFlipped 必须 invalidate", body.contains("invalidate()"));
        for (String forbidden : new String[]{"board", "arrows", "hints", "Piece", "engine", "Listener", "post("}) {
            assertFalse("setFlipped 不该碰 " + forbidden + "：\n" + body, body.contains(forbidden));
        }
    }

    /** 文字与棋子必须直立：整体 canvas 旋转会连字一起转，是被明确排除的做法。 */
    @Test
    public void viewNeverRotatesTheCanvas() throws IOException {
        File[] files = viewDir().listFiles((d, name) -> name.endsWith(".java"));
        assertTrue("view 包里没有源码", files != null && files.length > 0);
        for (File f : files) {
            String src = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            assertFalse(f.getName() + " 用了 canvas 旋转，文字会跟着倒过来",
                    src.contains("canvas.rotate") || src.contains("Matrix.setRotate")
                            || src.contains("canvas.save("));
        }
    }

    /** 版面只能有一处来源：视图不再自己算 cell/origin，全部走 BoardFrame。 */
    @Test
    public void layoutComesOnlyFromBoardFrame() throws IOException {
        String src = read("BoardView.java");
        assertFalse("BoardView 又自己算了 originX", src.contains("originX ="));
        assertFalse("BoardView 又自己算了 originY", src.contains("originY ="));
        assertFalse("BoardView 又自己算了 cell", src.contains("cell = Math.max"));
        assertTrue("orginX/originY/cell 字段应当已经移除",
                !src.contains("private float cell;") && !src.contains("private float originX;"));
        assertTrue("命中要复用同一份映射", src.contains("return frame().locate(x, y);"));
    }

    /** 河界断口、河界文字与盘边标锚点都必须走物理位置，否则翻转后断线/文字会错位。 */
    @Test
    public void riverAndLabelsUsePhysicalAnchors() throws IOException {
        String src = read("BoardView.java");
        assertTrue("河界断口要按物理上下取", src.contains("riverGap(4)"));
        assertTrue("河界文字钉在物理位置", src.contains("riverLeftTextX()"));
        assertTrue("河界文字钉在物理位置", src.contains("riverRightTextX()"));
        assertTrue("列标锚在物理下边", src.contains("columnLabelBaselineY()"));
        assertTrue("行标锚在物理左边", src.contains("rowLabelRightX()"));
        assertFalse("河界文字不该跟着列号镜像",
                src.contains("centerX(1) + cell * 0.5f") || src.contains("centerX(7) - cell * 0.5f"));
        assertFalse("竖线不该再从顶点画到第 4 行（翻转后会把断口拉偏）",
                src.contains("canvas.drawLine(x, f.top(), x, f.centerY(4)"));
    }
}
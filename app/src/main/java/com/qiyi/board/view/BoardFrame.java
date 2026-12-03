package com.qiyi.board.view;

import com.qiyi.board.model.Board;
import com.qiyi.board.model.BoardKind;

/**
 * 视图像素映射：把棋盘行列号换算成视图内像素，并负责把触摸点反解为行列号。
 *
 * <p>纯 Java，不引用任何 android 类，因此可以在 JVM 单元测试里直接构造断言。
 * {@link BoardView} 只管画，所有换算都走这里——棋子、棋线、选中/预选、提示、箭头与盘边标
 * 因此共用同一套映射，翻转时不可能出现「画的一处、点的另一处」。
 *
 * <p><b>翻转</b>是 180° 视角：行、列索引都镜像到物理的另一侧，但 {@link #cellSize()}、
 * {@link #left()}、{@link #right()}、{@link #top()}、{@link #bottom()} 这些版面量完全不变，
 * 所以棋盘的位置、大小、线距一律不动，只有「哪个行列画在哪里」变。
 *
 * <p>文字不参与旋转：需要直立的字（棋子、河界、盘边标）用的是物理位置，而物理位置在
 * 180° 视角下本来就对称（河界断口、盘边标锚点都落在中线上或板边），因此调用方只要按
 * 物理位置画字，翻转后字自然直立。
 */
public final class BoardFrame implements BoardGeometry {

    /** 四周留给盘边标的相对边距（取视口短边的比例），与原实现一致。 */
    private static final float LABEL_PAD_RATIO = 0.06f;

    /** 反解触摸点时允许偏离交叉点中心的距离（格数），超过视为误触。 */
    private static final float HIT_TOLERANCE = 0.6f;

    private final int width;
    private final int height;
    private final int rows;
    private final int cols;
    private final boolean flipped;
    private final float labelPad;
    private final float cell;
    private final float originX;
    private final float originY;

    private BoardFrame(int width, int height, int rows, int cols, boolean flipped) {
        this.width = width;
        this.height = height;
        this.rows = Math.max(1, rows);
        this.cols = Math.max(1, cols);
        this.flipped = flipped;
        this.labelPad = Math.min(width, height) * LABEL_PAD_RATIO;
        // 可用宽高不能为 0，否则 cell 会退化成 0 或负数。
        float availableW = Math.max(1f, width - 2f * labelPad);
        float availableH = Math.max(1f, height - 2f * labelPad);
        float cellW = cols > 1 ? availableW / (cols - 1) : availableW;
        float cellH = rows > 1 ? availableH / (rows - 1) : availableH;
        this.cell = Math.max(1f, Math.min(cellW, cellH));
        this.originX = Math.max(0f, (width - cell * (cols - 1)) / 2f);
        this.originY = Math.max(0f, (height - cell * (rows - 1)) / 2f);
    }

    /**
     * 按视口尺寸与棋盘规模构造映射。
     *
     * @param flipped true 表示 180° 视角（黑方在下）
     */
    public static BoardFrame of(int width, int height, int rows, int cols, boolean flipped) {
        return new BoardFrame(width, height, rows, cols, flipped);
    }

    /** 行列号在该视角下对应的物理序号（0 为物理上/左）。 */
    public int displayRow(int row) {
        return flipped ? rows - 1 - row : row;
    }

    /** 列号在该视角下对应的物理序号（0 为物理左）。 */
    public int displayCol(int col) {
        return flipped ? cols - 1 - col : col;
    }

    @Override
    public float centerX(int col) {
        return originX + displayCol(col) * cell;
    }

    @Override
    public float centerY(int row) {
        return originY + displayRow(row) * cell;
    }

    @Override
    public float cellSize() {
        return cell;
    }

    @Override
    public int[] locate(float x, float y) {
        int shownCol = Math.round((x - originX) / cell);
        int shownRow = Math.round((y - originY) / cell);
        if (shownRow < 0 || shownRow >= rows || shownCol < 0 || shownCol >= cols) {
            return null;
        }
        int col = flipped ? cols - 1 - shownCol : shownCol;
        int row = flipped ? rows - 1 - shownRow : shownRow;
        // 落点距最近交叉点超过半格视为误触
        if (Math.abs(x - centerX(col)) > cell * HIT_TOLERANCE
                || Math.abs(y - centerY(row)) > cell * HIT_TOLERANCE) {
            return null;
        }
        return new int[]{row, col};
    }

    @Override
    public String coordinateLabel(int row, int col, Board target) {
        return labelFor(row, col, target);
    }

    /** 行列号对应的盘边标文字。与视角无关：标的是模型坐标，不是物理位置。 */
    public static String labelFor(int row, int col, Board target) {
        if (target == null) {
            return "";
        }
        if (target.kind() == BoardKind.GOMOKU) {
            return String.valueOf((char) ('A' + col)) + (row + 1);
        }
        // 象棋：列 1..9 自左向右，行 0..9 自上而下（第 1 行为黑方底线，与 FEN 第 1 段一致）
        return "(" + row + "," + (col + 1) + ")";
    }

    /** 棋盘左边界（物理坐标，与是否翻转无关）。 */
    public float left() {
        return originX;
    }

    /** 棋盘右边界（物理坐标）。 */
    public float right() {
        return originX + (cols - 1) * cell;
    }

    /** 棋盘上边界（物理坐标）。 */
    public float top() {
        return originY;
    }

    /** 棋盘下边界（物理坐标）。 */
    public float bottom() {
        return originY + (rows - 1) * cell;
    }

    /** 盘边标字号（与原实现一致：留白的 0.8 倍，且不小于 10）。 */
    public float labelTextSize() {
        return Math.max(10f, labelPad * 0.8f);
    }

    /**
     * 列标（下方一排数字/字母）的基线 Y。
     *
     * <p>锚在<b>物理下边</b>而不是「最后一行」：翻转后最后一行跑到了上方，
     * 若按行号取就会把这排字搬到棋盘顶部去。
     */
    public float columnLabelBaselineY() {
        return Math.min(height - 2f, bottom() + cell * 0.85f);
    }

    /**
     * 行标（左侧一列数字）的右对齐 X。
     *
     * <p>锚在<b>物理左边</b>，翻转后行标仍留在板左，只是数字随行号镜像。
     */
    public float rowLabelRightX() {
        return left() - cell * 0.25f;
    }

    /**
     * 河界文字「楚 河」的中心 X：钉在物理左半，不随视角镜像。
     *
     * <p>河界是棋盘上的装饰字，和棋线、盘边标一样属于「版面」，翻转时不动；
     * 若跟着列号镜像就成了「整体旋转」的近似做法，字形虽仍直立，位置却漂了。
     */
    public float riverLeftTextX() {
        return left() + cell * 1.5f;
    }

    /** 河界文字「汉 界」的中心 X：钉在物理右半。 */
    public float riverRightTextX() {
        return right() - cell * 1.5f;
    }

    /**
     * 河界断口：竖线在中间两条横线之间断开，返回物理上的 {上段终点, 下段起点}。
     *
     * <p>翻转后第 {@code upperRow} 行可能落在物理下方，因此这里按物理上下排序返回，
     * 调用方拿到的永远是「先上后下」，断口宽度恒为一格、位置恒在棋盘纵向正中。
     */
    public float[] riverGap(int upperRow) {
        float a = centerY(upperRow);
        float b = centerY(upperRow + 1);
        return new float[]{Math.min(a, b), Math.max(a, b)};
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int rows() {
        return rows;
    }

    public int cols() {
        return cols;
    }

    public boolean flipped() {
        return flipped;
    }
}
package com.qiyi.board.model;

/**
 * 单个棋子。{@code null} 表示空点，因此不需要 EMPTY 常量。
 *
 * <p>{@link Kind#QUEEN} 仅用于五子棋的“花/交换棋”预留，不参与摆棋胜负判断。
 */
public final class Piece {

    public enum Kind {
        /** 五子棋黑子，同时用作象棋黑方。 */
        BLACK,
        /** 五子棋白子，同时用作象棋红方。 */
        WHITE,
        /** 象棋红方（五子棋不使用）。 */
        RED
    }

    /**
     * 象棋的棋子类型。五子棋一律使用 {@link XiangqiType#NONE}。
     */
    public enum XiangqiType {
        NONE,
        GENERAL,
        ADVISOR,
        ELEPHANT,
        HORSE,
        CHARIOT,
        CANNON,
        SOLDIER
    }

    private final Kind kind;
    private final XiangqiType type;

    private Piece(Kind kind, XiangqiType type) {
        this.kind = kind;
        this.type = type;
    }

    public static Piece of(Kind kind, XiangqiType type) {
        if (kind == null) {
            throw new IllegalArgumentException("kind 不能为 null");
        }
        return new Piece(kind, type == null ? XiangqiType.NONE : type);
    }

    public Kind kind() {
        return kind;
    }

    public XiangqiType type() {
        return type;
    }

    /** 是否为红方（五子棋的白子按红方处理，便于统一“轮到谁”的显示）。 */
    public boolean isRedSide() {
        return kind == Kind.RED || kind == Kind.WHITE;
    }

    /** FEN 中的单字符：红方大写、黑方小写；NONE 返回 {@code 0}。 */
    public char fenChar() {
        char c;
        switch (type) {
            case GENERAL:
                c = 'k';
                break;
            case ADVISOR:
                c = 'a';
                break;
            case ELEPHANT:
                c = 'b';
                break;
            case HORSE:
                c = 'n';
                break;
            case CHARIOT:
                c = 'r';
                break;
            case CANNON:
                c = 'c';
                break;
            case SOLDIER:
                c = 'p';
                break;
            default:
                return '0';
        }
        return kind == Kind.BLACK ? c : Character.toUpperCase(c);
    }

    /** 按摆棋面板显示用的中文名。 */
    public String displayName() {
        if (type == XiangqiType.NONE) {
            return kind == Kind.BLACK ? "黑子" : "白子";
        }
        boolean red = kind != Kind.BLACK;
        switch (type) {
            case GENERAL:
                return red ? "帅" : "将";
            case ADVISOR:
                return red ? "仕" : "士";
            case ELEPHANT:
                return red ? "相" : "象";
            case HORSE:
                return "马";
            case CHARIOT:
                return "车";
            case CANNON:
                return "炮";
            case SOLDIER:
                return red ? "兵" : "卒";
            default:
                return "";
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Piece)) {
            return false;
        }
        Piece other = (Piece) o;
        return kind == other.kind && type == other.type;
    }

    @Override
    public int hashCode() {
        return kind.ordinal() * 31 + type.ordinal();
    }

    @Override
    public String toString() {
        return displayName();
    }
}

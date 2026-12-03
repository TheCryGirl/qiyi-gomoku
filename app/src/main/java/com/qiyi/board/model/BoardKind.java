package com.qiyi.board.model;

public enum BoardKind {
    GOMOKU("五子棋"),
    XIANGQI("象棋");

    private final String label;

    BoardKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}

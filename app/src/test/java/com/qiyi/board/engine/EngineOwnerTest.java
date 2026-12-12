package com.qiyi.board.engine;

import com.qiyi.board.model.BoardKind;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class EngineOwnerTest {
    @Rule public TemporaryFolder dir = new TemporaryFolder();
    @Test public void eachActivityOwnsOnlyItsRequestedEngineEvenWhenLibrariesAreMissing() {
        for (BoardKind kind : new BoardKind[]{BoardKind.GOMOKU, BoardKind.XIANGQI}) {
            EngineBridge one = EngineInstaller.create(kind, dir.getRoot(), dir.getRoot());
            EngineBridge two = EngineInstaller.create(kind, dir.getRoot(), dir.getRoot());
            assertNotSame(one, two);
            assertEquals(kind, one.boardKind());
            assertFalse(one.isAvailable());
            assertTrue(one.unavailableReason().contains(kind == BoardKind.GOMOKU ? "librapfi.so" : "libpikafish.so"));
            assertNotSame(one, EngineRegistry.of(kind));
        }
    }
}

package com.qiyi.board.engine;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.junit.Test;
import static org.junit.Assert.*;

public class ResourceRepairTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private EngineManifest manifest() {
        Properties p = new Properties();
        p.setProperty("files", "rapfi/a,rapfi/b");
        for (String s : new String[]{"a", "b"}) {
            p.setProperty("rapfi/" + s + ".size", "3");
            p.setProperty("rapfi/" + s + ".sha256", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        }
        return EngineManifest.fromProperties(p);
    }
    @Test public void repairsOnlyBrokenFilesAndVerifiesAll() throws Exception {
        Path root = folder.getRoot().toPath();
        Path dir = Files.createDirectory(root.resolve("rapfi"));
        Files.write(dir.resolve("a"), new byte[]{97,98,99});
        Files.write(dir.resolve("b"), new byte[]{99,98,97});
        int[] reads = {0};
        assertNull(AssetRepair.ensure(root.toFile(), manifest(), name -> {
            assertEquals("rapfi/b", name); reads[0]++;
            return new ByteArrayInputStream(new byte[]{97,98,99});
        }, null));
        assertTrue(manifest().verify(root.toFile()).ok());
        assertNull(AssetRepair.ensure(root.toFile(), manifest(), name -> {throw new AssertionError();}, null));
        assertEquals(1, reads[0]);
    }
    @Test public void failedCopyNeverRemovesPreviousData() throws Exception {
        Path root = folder.getRoot().toPath();
        Path dir = Files.createDirectory(root.resolve("rapfi"));
        Path target = dir.resolve("a");
        byte[] old = {1,2,3}; Files.write(target, old);
        for (byte[] broken : new byte[][]{{0},{3,2,1}}) {
            assertNotNull(AssetRepair.ensure(root.toFile(), manifest(), name -> new ByteArrayInputStream(broken), null));
            assertArrayEquals(old, Files.readAllBytes(target));
        }
        assertNotNull(AssetRepair.ensure(root.toFile(), manifest(), name -> {throw new IOException("read");}, null));
        assertArrayEquals(old, Files.readAllBytes(target));
        assertEquals(1, dir.toFile().list().length);
    }
    @Test public void assetsStayInTheirFlatEngineDirectory() {
        assertEquals("pikafish/net.nnue", EngineManifest.targetFor("nnue/net.nnue"));
        for (String path : new String[]{"rapfi/../x", "nnue/..", "rapfi/a/b", "nnue/a\\b", "rapfi/."}) {
            assertNull(path, EngineManifest.targetFor(path));
        }
    }
}

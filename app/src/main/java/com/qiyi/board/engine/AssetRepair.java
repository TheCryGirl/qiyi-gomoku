package com.qiyi.board.engine;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Serializes competing Activity starts. A bad entry never replaces a verified file. */
final class AssetRepair {
    private AssetRepair() {}

    interface Source {
        InputStream open(String name) throws IOException;
    }

    static synchronized String ensure(File root, EngineManifest manifest, Source source,
                                      EngineAssets.ProgressListener progress) {
        if (Thread.currentThread().isInterrupted()) return "引擎准备已取消";
        EngineManifest.Status before = manifest.verify(root);
        if (before.ok()) return null;
        List<EngineManifest.Entry> broken = before.failed();
        if (broken.isEmpty()) return before.reason();
        byte[] buffer = new byte[64 * 1024];
        int index = 0;
        for (EngineManifest.Entry entry : broken) {
            if (Thread.currentThread().isInterrupted()) return "引擎准备已取消";
            if (progress != null) progress.onProgress(entry.target(), ++index, broken.size());
            try {
                replace(new File(root, entry.target()).toPath(), entry, source, buffer);
            } catch (IOException e) {
                return "更新 " + entry.asset() + " 失败：" + e.getMessage();
            }
        }
        EngineManifest.Status after = manifest.verify(root);
        return after.ok() ? null : "引擎资源复验未通过：" + after.reason();
    }

    private static void replace(Path target, EngineManifest.Entry entry, Source source, byte[] buffer)
            throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        try {
            try (InputStream in = source.open(entry.asset()); OutputStream out = Files.newOutputStream(tmp)) {
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("已取消");
                    out.write(buffer, 0, n);
                }
            }
            long size = Files.size(tmp);
            if (size == 0 || (entry.bytes() > 0 && size != entry.bytes())) throw new IOException("大小不符");
            if (!entry.sha256().isEmpty() && !entry.sha256().equalsIgnoreCase(EngineManifest.sha256(tmp.toFile()))) {
                throw new IOException("SHA-256 校验失败");
            }
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("已取消");
            // Same directory: never unlink the old weight before its replacement is ready.
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}

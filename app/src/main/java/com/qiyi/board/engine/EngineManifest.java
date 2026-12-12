package com.qiyi.board.engine;

import android.content.res.AssetManager;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/**
 * 引擎资源清单：描述「哪些资源文件是必需的、多大、什么哈希」。
 *
 * <h2>为什么需要它</h2>
 * 只判断「目录里有任意非空文件」是不够的：
 * <ul>
 *   <li>Rapfi 目录里只要有一个非空文件就会被判为就绪，<b>权重缺失也能蒙混过关</b>，
 *       直到真机跑到搜索才失败；</li>
 *   <li>复制被中断可能留下不完整文件；</li>
 *   <li>App 升级换了权重版本时，旧文件必须重拷。</li>
 * </ul>
 * 因此按清单逐项校验「存在 + 大小 + SHA-256」，任一项不符即判为需要重新安装。
 *
 * <h2>清单格式（与原生 Worker 的契约，{@code assets/engine-manifest.properties}）</h2>
 * <pre>
 * version=1
 * files=nnue/pikafish.nnue,rapfi/config.toml,rapfi/&lt;weight&gt;.bin
 * nnue/pikafish.nnue.size=12345678
 * nnue/pikafish.nnue.sha256=&lt;64 位小写十六进制&gt;
 * rapfi/config.toml.size=1234
 * rapfi/config.toml.sha256=...
 * </pre>
 * {@code files} 是逗号分隔的 <b>assets 相对路径</b>。落盘目标规则：
 * {@code nnue/*} → {@code filesDir/engine/pikafish/<文件名>}；
 * {@code rapfi/*} → {@code filesDir/engine/rapfi/<文件名>}（平铺，同时作为进程 cwd）。
 * 某项缺 {@code size} 或 {@code sha256} 时，该项只做「存在且非空」校验。
 *
 * <p><b>没有清单就是资源未齐</b>：本类不提供「猜一个默认清单」的兜底，
 * 以免把「未打包资源」误判成「已就绪」。
 */
public final class EngineManifest {

    private static final String TAG = "EngineManifest";

    /** 清单在 assets 里的路径。 */
    public static final String ASSET_PATH = "engine-manifest.properties";

    /** Pikafish 资源在 assets 下的目录前缀。 */
    private static final String PIKAFISH_PREFIX = "nnue/";
    /** Rapfi 资源在 assets 下的目录前缀。 */
    private static final String RAPFI_PREFIX = "rapfi/";

    /** 一个必需资源。 */
    public static final class Entry {
        private final String asset;
        private final String target;
        private final long bytes;
        private final String sha256;

        Entry(String asset, String target, long bytes, String sha256) {
            this.asset = asset;
            this.target = target;
            this.bytes = bytes;
            this.sha256 = sha256;
        }

        /** assets 内的相对路径。 */
        public String asset() {
            return asset;
        }

        /** 相对 {@code filesDir/engine} 的落盘路径。 */
        public String target() {
            return target;
        }

        /** 期望字节数；{@code 0} 表示清单未提供。 */
        public long bytes() {
            return bytes;
        }

        /** 期望 SHA-256（小写十六进制）；空串表示清单未提供。 */
        public String sha256() {
            return sha256;
        }
    }

    /** 校验结果。 */
    public static final class Status {
        private final boolean ok;
        private final String reason;
        private final List<Entry> failed;
        private final boolean manifestPresent;

        Status(boolean ok, String reason, List<Entry> failed, boolean manifestPresent) {
            this.ok = ok;
            this.reason = reason;
            this.failed = failed;
            this.manifestPresent = manifestPresent;
        }

        public boolean ok() {
            return ok;
        }

        /** 不通过时的可读原因；通过时为 {@code null}。 */
        public String reason() {
            return reason;
        }

        public List<Entry> failed() {
            return failed;
        }

        /** APK 内是否存在清单文件。为 false 时表示资源未打包。 */
        public boolean manifestPresent() {
            return manifestPresent;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final int version;
    private final boolean fromAssets;

    private EngineManifest(boolean fromAssets, int version) {
        this.fromAssets = fromAssets;
        this.version = version;
    }

    public List<Entry> entries() {
        return entries;
    }

    public int version() {
        return version;
    }

    /** 是否真的读到了 APK 内的清单。 */
    public boolean fromAssets() {
        return fromAssets;
    }

    /**
     * 读取 {@code assets/engine-manifest.properties}。
     *
     * @return 清单；文件不存在时返回 {@code fromAssets() == false} 的空清单
     */
    public static EngineManifest load(AssetManager assets) {
        try (InputStream in = assets.open(ASSET_PATH)) {
            Properties props = new Properties();
            props.load(in);
            return fromProperties(props);
        } catch (IOException e) {
            Log.w(TAG, "assets/" + ASSET_PATH + " 不存在或不可读：" + e.getMessage()
                    + "（判定为引擎资源未打包）");
            return new EngineManifest(false, 0);
        }
    }

    /** 从 properties 构造（抽出来便于单测，不依赖 Android）。 */
    static EngineManifest fromProperties(Properties props) {
        EngineManifest manifest = new EngineManifest(true, parseInt(props.getProperty("version")));
        String files = props.getProperty("files", "").trim();
        if (files.isEmpty()) {
            Log.w(TAG, "清单缺少 files 项");
            return manifest;
        }
        // 用 LinkedHashSet 去重并保持顺序，避免清单里重复项被拷两遍
        Set<String> seen = new LinkedHashSet<>();
        for (String raw : files.split(",")) {
            String asset = raw.trim();
            if (asset.isEmpty()) {
                continue;
            }
            if (!seen.add(asset)) {
                Log.w(TAG, "清单中重复条目，已忽略：" + asset);
                continue;
            }
            String target = targetFor(asset);
            if (target == null) {
                Log.w(TAG, "清单条目的路径不在已知目录下，已忽略：" + asset);
                continue;
            }
            long bytes = parseLong(props.getProperty(asset + ".size"));
            String sha = props.getProperty(asset + ".sha256", "").trim().toLowerCase(java.util.Locale.ROOT);
            manifest.entries.add(new Entry(asset, target, bytes, sha));
        }
        Log.i(TAG, "已加载引擎资源清单 v" + manifest.version + "，共 "
                + manifest.entries.size() + " 项");
        return manifest;
    }

    /**
     * assets 路径 → 落盘相对路径。
     * {@code nnue/x} → {@code pikafish/x}；{@code rapfi/x} → {@code rapfi/x}（平铺）。
     * 其它前缀返回 {@code null}（清单写错时宁可忽略并告警，也不乱落到未知目录）。
     */
    static String targetFor(String asset) {
        String leaf = asset.substring(asset.indexOf('/') + 1);
        if (leaf.equals(".") || leaf.equals("..") || leaf.contains("/") || leaf.contains("\\")) return null;
        if (asset.startsWith(PIKAFISH_PREFIX)) {
            String name = asset.substring(PIKAFISH_PREFIX.length());
            return name.isEmpty() ? null : EngineAssets.PIKAFISH_DIR + "/" + name;
        }
        if (asset.startsWith(RAPFI_PREFIX)) {
            String name = asset.substring(RAPFI_PREFIX.length());
            return name.isEmpty() ? null : EngineAssets.RAPFI_DIR + "/" + name;
        }
        return null;
    }

    /** 校验 {@code filesDir/engine} 下的文件是否与清单一致。 */
    public Status verify(File engineRoot) {
        if (!fromAssets) {
            return new Status(false,
                    "APK 内没有 " + ASSET_PATH + "，无法确认引擎资源是否齐全（判定为未就绪）。",
                    new ArrayList<>(), false);
        }
        if (entries.isEmpty()) {
            return new Status(false, ASSET_PATH + " 存在但没有可用的 files 条目。",
                    new ArrayList<>(), true);
        }
        List<Entry> bad = new ArrayList<>();
        StringBuilder reason = new StringBuilder();
        for (Entry e : entries) {
            File f = new File(engineRoot, e.target());
            if (!f.isFile()) {
                bad.add(e);
                append(reason, e.target() + " 缺失");
                continue;
            }
            if (f.length() == 0) {
                bad.add(e);
                append(reason, e.target() + " 为空");
                continue;
            }
            if (e.bytes() > 0 && f.length() != e.bytes()) {
                bad.add(e);
                append(reason, e.target() + " 大小不符（期望 " + e.bytes() + "，实际 "
                        + f.length() + "）");
                continue;
            }
            if (!e.sha256().isEmpty()) {
                String actual = sha256(f);
                if (actual == null || !actual.equalsIgnoreCase(e.sha256())) {
                    bad.add(e);
                    append(reason, e.target() + " 校验和不符");
                }
            }
        }
        if (bad.isEmpty()) {
            return new Status(true, null, bad, true);
        }
        return new Status(false, reason.toString(), bad, true);
    }

    private static void append(StringBuilder sb, String text) {
        if (sb.length() > 0) {
            sb.append("；");
        }
        sb.append(text);
    }

    /** 计算文件 SHA-256（小写十六进制）；失败返回 {@code null}。 */
    public static String sha256(File file) {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
            return toHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            Log.w(TAG, "计算 SHA-256 失败: " + file, e);
            return null;
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static long parseLong(String value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static int parseInt(String value) {
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

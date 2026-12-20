package com.qiyi.board.engine;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * 测试用假引擎：一个<b>真实子进程</b>，通过真实管道按 Piskvork / UCI 的最小骨架回应，
 * 并把收到的每条命令追加写进工作目录的 {@code commands.txt}，供断言「进程是否复用」、
 * 「有没有重发清表命令」。
 *
 * <p>行为由工作目录里的标记文件控制：
 * <ul>
 *   <li>{@code hold}：第一轮搜索只给进度、不给终局，等停止命令（模拟「正在搜索中」）；</li>
 *   <li>{@code silent}：永不回应 {@code ABOUT} 或 {@code isready}（模拟握手超时）；</li>
 *   <li>{@code loading}：等待测试放行，模拟仍在加载权重的进程；</li>
 *   <li>{@code drop-barrier-once}：每次搜索结束后吞掉第一条 {@code ABOUT}
 *       （模拟 Rapfi 的 thinking 窗口把普通命令丢掉）。</li>
 * </ul>
 * 这里只验证 I/O 契约，不代表任何棋力。
 */
public final class FakeEngineMain {

    private FakeEngineMain() {
    }

    public static void main(String[] args) throws Exception {
        String protocol = args.length > 0 ? args[0] : "pikafish";
        boolean xiangqi = "pikafish".equals(protocol);
        boolean hold = new File("hold").isFile();
        boolean silent = new File("silent").isFile();
        boolean dropBarrier = new File("drop-barrier-once").isFile();

        PrintWriter out = new PrintWriter(
                new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
        try (PrintWriter log = new PrintWriter(new OutputStreamWriter(
                new FileOutputStream("commands.txt", true), StandardCharsets.UTF_8), true)) {
            log.println("#PROCESS " + protocol);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(System.in, StandardCharsets.UTF_8));
            boolean holding = hold;
            boolean dropNextBarrier = false;
            boolean inBoard = false;
            String line;
            while ((line = in.readLine()) != null) {
                String cmd = line.trim();
                log.println(cmd);
                if (cmd.isEmpty()) {
                    continue;
                }
                if (inBoard) {
                    if ("DONE".equals(cmd)) {
                        inBoard = false;
                    }
                    continue;
                }
                if (xiangqi) {
                    if ("uci".equals(cmd)) {
                        out.println("id name FakePikafish");
                        out.println("uciok");
                        continue;
                    }
                    if ("isready".equals(cmd)) {
                        if (silent) continue;
                        long deadline = System.nanoTime() + 10_000_000_000L;
                        while (new File("loading").isFile() && System.nanoTime() < deadline) {
                            Thread.sleep(10);
                        }
                        out.println("readyok");
                        continue;
                    }
                    if ("quit".equals(cmd)) {
                        return;
                    }
                    if (cmd.startsWith("go ")) {
                        if (holding) {
                            holding = false;
                            out.println("info depth 1 multipv 1 score cp 5 pv a0a1");
                        } else {
                            out.println("info depth 7 multipv 1 score cp 10 pv b0b1");
                            out.println("bestmove b0b1");
                        }
                        continue;
                    }
                    if ("stop".equals(cmd)) {
                        out.println("bestmove a0a1");
                        continue;
                    }
                    continue;
                }
                // —— Piskvork / Yixin-Board ——
                if ("ABOUT".equals(cmd)) {
                    if (silent) {
                        continue;
                    }
                    if (dropNextBarrier) {
                        dropNextBarrier = false;   // 模拟「思考中」把这条命令吞掉
                        continue;
                    }
                    out.println("name=\"Rapfi\", version=\"fake\", author=\"tester\", country=\"CN\"");
                    continue;
                }
                if ("YXSHOWINFO".equals(cmd)) {
                    out.println("MESSAGE FakeRapfi");
                    out.println("MESSAGE INFO MAX_THREAD_NUM 256");
                    out.println("MESSAGE INFO MAX_HASH_SIZE 30");
                    continue;
                }
                if (cmd.startsWith("START ")) {
                    out.println("OK");
                    continue;
                }
                if ("END".equals(cmd)) {
                    return;
                }
                if ("YXBOARD".equals(cmd)) {
                    inBoard = true;
                    continue;
                }
                if (cmd.startsWith("YXNBEST ")) {
                    if (holding) {
                        holding = false;
                        out.println("INFO PV 0");
                        out.println("INFO DEPTH 1");
                        out.println("INFO EVAL 3");
                        out.println("INFO BESTLINE 3,3");
                        out.println("INFO PV DONE");
                    } else {
                        out.println("INFO PV 0");
                        out.println("INFO DEPTH 9");
                        out.println("INFO EVAL 21");
                        out.println("INFO BESTLINE 9,6");
                        out.println("INFO PV DONE");
                        out.println("9,6");
                    }
                    dropNextBarrier = dropBarrier;
                    continue;
                }
                if ("STOP".equals(cmd)) {
                    out.println("3,3");
                    dropNextBarrier = dropBarrier;
                    continue;
                }
                // 其余命令按协议约定静默吞掉（INFO MAX_DEPTH 等）
            }
        }
    }
}

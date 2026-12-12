package com.qiyi.board.integration;

import com.qiyi.board.engine.*;
import com.qiyi.board.model.*;
import com.qiyi.board.settings.SearchSettings;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

/** Run the classic adapters through real subprocess pipes. Verifies protocol, reuse and result isolation, not playing strength. */
public class ClassicSearchContractTest {
    @Rule public TemporaryFolder dir = new TemporaryFolder();
    public static class Peer {
        public static void main(String[] args) throws Exception {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
                 PrintWriter log = new PrintWriter(new OutputStreamWriter(new FileOutputStream("commands.txt",true), StandardCharsets.UTF_8))) {
                log.println("#PROCESS"); log.flush();
                boolean delayFirst = new File("delay-first").isFile(), waiting=false, first=true;
                boolean rapfi=false;
                for (String cmd; (cmd = in.readLine()) != null;) {
                    log.println(cmd); log.flush();
                    if (cmd.equals("uci")) System.out.println("uciok");
                    if (cmd.equals("isready")) System.out.println("readyok");
                    if (cmd.equals("ABOUT")) System.out.println("name=\"Rapfi\", version=\"fixture\", author=\"test\", country=\"CN\"");
                    if (cmd.equals("YXSHOWINFO")) System.out.println("MESSAGE Rapfi fixture\nMESSAGE INFO MAX_THREAD_NUM 256\nMESSAGE INFO MAX_HASH_SIZE 30");
                    if (cmd.equalsIgnoreCase("quit") || cmd.equals("END")) break;
                    if (cmd.startsWith("go ")) {
                        if (delayFirst && first) { waiting=true; first=false; System.out.println("info depth 8 multipv 1 score cp 2 pv b2e2"); }
                        else System.out.println("info depth 9 multipv 1 score cp 21 pv h2e2\nbestmove h2e2");
                    }
                    if (waiting && cmd.equalsIgnoreCase("stop")) {
                        waiting=false; System.out.println(rapfi ? "INFO PV 0\nINFO DEPTH 99\nINFO BESTLINE 1,1\nINFO PV DONE\n1,1" : "info depth 99 multipv 1 score cp 900 pv b2e2\nbestmove b2e2");
                    }
                    if (cmd.startsWith("START ")) {rapfi=true; System.out.println("OK");}
                    if (cmd.startsWith("YXNBEST ")) {
                        if(delayFirst && first){first=false;waiting=true;System.out.println("INFO PV 0\nINFO DEPTH 8\nINFO BESTLINE 1,1\nINFO PV DONE");}
                        else System.out.println("INFO PV 0\nINFO DEPTH 9\nINFO EVAL 21\nINFO WINRATE 0.93\nINFO BESTLINE 9,6\nINFO PV DONE\n9,6");
                    }
                    if (cmd.startsWith("YXBALANCE")) {
                        System.out.println("INFO PV 0\nINFO DEPTH 9\nINFO WINRATE 0.501\nINFO BESTLINE 9,6 9,7\nINFO PV DONE\n"
                                + (cmd.startsWith("YXBALANCETWO") ? "9,6 9,7" : "9,6"));
                    }
                    System.out.flush();
                }
                log.println("#EOF");
            }
        }
    }
    private File peer() throws Exception {
        boolean win = File.separatorChar == '\\';
        String java = new File(System.getProperty("java.home"), win ? "bin/java.exe" : "bin/java").getPath();
        String cp = new File(Peer.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
        String cls = Peer.class.getName();
        String script = win ? "@echo off\r\nchcp 65001 >nul\r\n\"" + java + "\" -cp \"" + cp + "\" " + cls + "\r\n"
                : "#!/bin/sh\nexec '" + java.replace("'","'\\''") + "' -cp '" + cp.replace("'","'\\''") + "' '" + cls + "'\n";
        File f = dir.newFile(win ? "peer.cmd" : "peer.sh"); Files.write(f.toPath(),script.getBytes(StandardCharsets.UTF_8));
        if (!win) assertTrue(f.setExecutable(true)); return f;
    }
    private void verify(boolean xiangqi, boolean depth) throws Exception {
        File exe=peer(), work=dir.getRoot(), weight=dir.newFile("test.nnue"); Files.write(weight.toPath(),new byte[]{1});
        Board board=xiangqi?new XiangqiBoard():new GomokuBoard(); board.reset();
        String text=xiangqi?Fen.encode((XiangqiBoard) board):"b5,7;w4,7;turn=b";
        SearchSettings s=new SearchSettings(); assertEquals(3000,s.moveTimeMs()); assertEquals(12,s.depth()); assertEquals(3,s.multiPv());
        AbstractEngineBridge bridge=xiangqi?new PikafishEngine(exe,work,weight):new RapfiEngine(exe,work,15);
        SearchRequest req=SearchRequest.builder(board,text,37L).byDepth(depth).depth(s.depth()).moveTimeMillis(s.moveTimeMs()).multiPv(s.multiPv()).watchdogMillis(8000).build();
        CountDownLatch done=new CountDownLatch(1); List<EngineResult> updates=new ArrayList<>(); EngineResult[] last={null}; String[] error={null};
        StopToken stop=bridge.search(req,new EngineCallback(){public void onProgress(EngineResult r){updates.add(r);}public void onFinished(EngineResult r,boolean failed,String msg){last[0]=r;error[0]=failed?String.valueOf(msg):null;done.countDown();}});
        try {assertTrue("fixture timeout",done.await(15,TimeUnit.SECONDS));}finally{if(stop.isRunning())stop.stop();bridge.shutdown();}
        assertNull(error[0]); assertEquals(1,updates.size()); assertEquals(1,updates.get(0).multiPvIndex()); assertEquals(9,updates.get(0).depth()); assertEquals(xiangqi?"h2e2":"9,6",last[0].bestMove());
        List<String> commands=Files.readAllLines(new File(work,"commands.txt").toPath(),StandardCharsets.UTF_8);
        if(xiangqi){assertTrue(commands.contains("position fen "+text));assertTrue(commands.contains(depth?"go depth 12":"go movetime 3000"));assertTrue(commands.contains("setoption name MultiPV value 3"));}
        else {assertTrue(commands.contains(depth ? "INFO MAX_DEPTH 12" : "INFO MAX_DEPTH 99"));assertEquals(!depth,commands.contains("INFO TIMEOUT_TURN 3000"));assertTrue(commands.contains("YXNBEST 3"));assertTrue(commands.contains("5,7,1"));assertTrue(commands.contains("4,7,2"));}
    }
    private void successivePositions(boolean xiangqi) throws Exception {
        File exe=peer(), work=dir.getRoot(), net=dir.newFile("test.nnue"); Files.write(net.toPath(),new byte[]{1});
        AbstractEngineBridge bridge=xiangqi?new PikafishEngine(exe,work,net):new RapfiEngine(exe,work,15);
        Board board=xiangqi?new XiangqiBoard():new GomokuBoard(); board.reset();
        String start=xiangqi?Fen.encode((XiangqiBoard)board):"b5,7;w4,7;turn=b";
        String next=xiangqi?"rnbakabnr/9/1c5c1/p1p1p1p1p/9/9/P1P1P1P1P/1C2C4/9/RNBAKABNR b - - 0 1":"b5,7;w4,7;b9,6;turn=w";
        try {
            for(int n=0;n<2;n++) {
                CountDownLatch done=new CountDownLatch(1); String[] problem={null}; long token=50+n;
                SearchRequest req=SearchRequest.builder(board,n==0?start:next,token).byDepth(true).depth(12).multiPv(3).watchdogMillis(8000).build();
                bridge.search(req,new EngineCallback(){ public void onProgress(EngineResult r){} public void onFinished(EngineResult r,boolean failed,String error){
                    if(failed || r==null || r.requestToken()!=token)problem[0]="incorrect completion: "+error;done.countDown();}});
                assertTrue("new position got no result",done.await(15,TimeUnit.SECONDS));assertNull(problem[0]);
            }
            List<String> log=Files.readAllLines(new File(work,"commands.txt").toPath(),StandardCharsets.UTF_8);
            assertEquals("positions must share a single process",1,Collections.frequency(log,"#PROCESS"));
            if(xiangqi){
                assertTrue(log.contains("position fen "+start)); assertTrue(log.contains("position fen "+next));
                assertEquals(2,Collections.frequency(log,"go depth 12"));
                for(String command:log.subList(log.indexOf("go depth 12")+1,log.size())){
                    assertFalse("warm search cleared or reallocated TT: "+command,command.equals("ucinewgame") || command.startsWith("setoption name Hash ") || command.startsWith("setoption name Threads ") || command.contains("Clear Hash"));
                }
            }else{
                assertEquals(2,Collections.frequency(log,"YXBOARD"));assertEquals(2,Collections.frequency(log,"YXNBEST 3"));
                List<String> after=log.subList(log.indexOf("YXNBEST 3")+1,log.size());
                assertTrue("actual new black stone and correct SELF/OPPO expected",after.contains("9,6,2"));
                for(String c:after)assertFalse("warm search reset: "+c,c.startsWith("START ") || c.equals("RESTART") || c.equals("YXHASHCLEAR") || c.startsWith("INFO HASH_SIZE ") || c.startsWith("INFO SEARCH_TYPE "));
            }
        } finally {bridge.shutdown();}
    }
    @Test public void replacingActiveSearchDrainsOldMoveBeforeStartingOnNewRoot() throws Exception {replaceActive(true);}
    @Test public void rapfiStopDrainsOldCoordinateBeforeNextBoard() throws Exception {replaceActive(false);}
    private void replaceActive(boolean xiangqi) throws Exception {
        File exe=peer(), net=dir.newFile("test.nnue"); Files.write(net.toPath(),new byte[]{1}); dir.newFile("delay-first");
        AbstractEngineBridge engine=xiangqi?new PikafishEngine(exe,dir.getRoot(),net):new RapfiEngine(exe,dir.getRoot(),15);
        Board board=xiangqi?new XiangqiBoard():new GomokuBoard(); board.reset();
        CountDownLatch firstPv=new CountDownLatch(1), secondDone=new CountDownLatch(1);
        List<Integer> depths=new CopyOnWriteArrayList<>();String[] move={null};
        try {
            engine.search(SearchRequest.builder(board,xiangqi?Fen.encode((XiangqiBoard)board):"b0,0;turn=w",101).watchdogMillis(8000).build(), new EngineCallback(){
                public void onProgress(EngineResult r){firstPv.countDown();} public void onFinished(EngineResult r,boolean failed,String err){} });
            assertTrue(firstPv.await(10,TimeUnit.SECONDS));
            engine.search(SearchRequest.builder(board,xiangqi?"3k5/9/9/9/9/9/9/9/9/5K3 b - - 0 1":"b0,0;w8,8;turn=b",102).watchdogMillis(8000).build(),new EngineCallback(){
                public void onProgress(EngineResult r){depths.add(r.depth());}public void onFinished(EngineResult r,boolean failed,String err){move[0]=failed?err:r.bestMove();secondDone.countDown();}});
            assertTrue(secondDone.await(12,TimeUnit.SECONDS));assertEquals(xiangqi?"h2e2":"9,6",move[0]);assertEquals(Collections.singletonList(9),depths);
            List<String> log=Files.readAllLines(new File(dir.getRoot(),"commands.txt").toPath(),StandardCharsets.UTF_8);
            assertEquals(1,Collections.frequency(log,"#PROCESS")); assertTrue(log.contains(xiangqi?"stop":"STOP"));
        } finally {engine.shutdown();}
    }
    @Test public void rapfiBalancesOnlyOneMoveAndLabelsWinRateByColor() throws Exception {
        RapfiEngine engine = new RapfiEngine(peer(), dir.getRoot(), 15);
        GomokuBoard board = new GomokuBoard();
        try {
            for (int round = 0; round < 3; round++) {
                boolean balance = round == 0;
                boolean whiteToMove = round != 2;
                CountDownLatch done = new CountDownLatch(1);
                com.qiyi.board.result.SearchPick pick = new com.qiyi.board.result.SearchPick();
                String[] error = {null};
                String position = whiteToMove ? "b7,7;w7,8;b8,7;turn=w" : "b7,7;w7,8;turn=b";
                engine.search(SearchRequest.builder(board, position, 31 + round)
                        .balance(balance).blockedMoves(balance ? Arrays.asList("0,0", "1,1") : Collections.emptyList())
                        .watchdogMillis(5000).build(), new EngineCallback() {
                    public void onProgress(EngineResult r) {pick.merge(r);}
                    public void onFinished(EngineResult r, boolean failed, String msg) {
                        if (failed) error[0] = msg;
                        pick.merge(r);
                        done.countDown();
                    }
                });
                assertTrue("Rapfi did not finish", done.await(10, TimeUnit.SECONDS));
                assertNull(error[0]);
                assertEquals("单手建议必须是一个能在棋盘上画出的坐标", "9,6", pick.finalMove());
                String panel = com.qiyi.board.result.PickText.panel(pick, BoardKind.GOMOKU, 15, 15,
                        com.qiyi.board.result.PickText.State.FINISHED, null);
                String expected = balance ? "推荐落子后：黑方 49.9% ｜ 白方 50.1%"
                        : whiteToMove ? "黑方 7.0% ｜ 白方 93.0%" : "黑方 93.0% ｜ 白方 7.0%";
                assertEquals("建议走 J7 ｜ " + expected, panel);
                if (whiteToMove) {
                    assertEquals(balance ? "暂无胜率" : expected,
                            com.qiyi.board.result.PickText.swap2ColorEstimate(pick,
                                    com.qiyi.board.result.PickText.State.FINISHED));
                }
            }
            List<String> commands = Files.readAllLines(new File(dir.getRoot(), "commands.txt").toPath(), StandardCharsets.UTF_8);
            int biasSearch = commands.indexOf("YXBALANCEONE 0");
            int blocked = commands.indexOf("YXBLOCK 0,0 1,1 DONE");
            assertTrue("先写开局落点限制，再开始平衡搜索", blocked >= 0 && biasSearch > blocked);
            int ordinarySearch = commands.indexOf("YXNBEST 1");
            assertTrue("普通分析前必须清除上轮开局限制", ordinarySearch > biasSearch
                    && commands.subList(biasSearch + 1, ordinarySearch).contains("YXBLOCKRESET"));
            assertFalse(commands.contains("YXBALANCETWO 0"));
        } finally { engine.shutdown(); }
    }

    @Test public void xiangqiContinuesWithoutColdStartOrHashReset() throws Exception {successivePositions(true);}
    @Test public void gomokuContinuesWithoutColdStartOrHashReset() throws Exception {successivePositions(false);}
    @Test public void xiangqiTime() throws Exception {verify(true,false);}
    @Test public void xiangqiDepth() throws Exception {verify(true,true);}
    @Test public void gomokuTime() throws Exception {verify(false,false);}
    @Test public void gomokuDepth() throws Exception {verify(false,true);}
}

package com.qiyi.board.testrunner;

import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

/** The script passes every test class discovered in the current test source tree. */
public final class RunTests {
    private RunTests() {}

    public static void main(String[] args) throws ClassNotFoundException {
        if (args.length < 2) {
            throw new IllegalArgumentException("Usage: RunTests <project root> <test class>...");
        }
        System.setProperty("qiyi.project.root", args[0]);
        Class<?>[] classes = new Class<?>[args.length - 1];
        for (int i = 0; i < classes.length; i++) {
            classes[i] = Class.forName(args[i + 1]);
        }
        Result result = JUnitCore.runClasses(classes);
        for (Failure failure : result.getFailures()) {
            System.out.println("FAIL: " + failure.getTestHeader());
            System.out.println(failure.getTrace());
        }
        System.out.printf("classes=%d tests=%d failures=%d ignored=%d timeMs=%d%n",
                classes.length, result.getRunCount(), result.getFailureCount(),
                result.getIgnoreCount(), result.getRunTime());
        boolean ok = result.wasSuccessful() && result.getRunCount() > 0;
        System.out.println(ok ? "RESULT: PASS" : "RESULT: FAIL");
        if (!ok) System.exit(1);
    }
}

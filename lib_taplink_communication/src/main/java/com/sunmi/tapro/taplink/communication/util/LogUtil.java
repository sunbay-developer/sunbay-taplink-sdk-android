package com.sunmi.tapro.taplink.communication.util;

import android.util.Log;

import com.sunmi.tapro.taplink.communication.logstore.SdkLogGate;
import com.sunmi.tapro.taplink.communication.logstore.SdkLogStore;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Output various levels of log to console
 * Message character length is unlimited, default Log is limited, excess parts are not output
 * Output log header has links, can click to link to execution code file location
 * Can directly output msg, using default Tag
 * Supports setting LEVEL, levels below LEVEL will not print log
 */
public class LogUtil {
    private static final String TAG = "LogUtil";
    public static int LEVEL = Log.VERBOSE;

    public static void setDebuggable(boolean isDebuggable) {
        LEVEL = isDebuggable ? Log.VERBOSE : Log.INFO;
    }

    public static void setLevel(int level) {
        LEVEL = level;
    }

    public static void v(String TAG, String msg) {
        emit(Log.VERBOSE, TAG, msg);
    }

    public static void d(String TAG, String msg) {
        emit(Log.DEBUG, TAG, msg);
    }

    public static void i(String TAG, String msg) {
        emit(Log.INFO, TAG, msg);
    }

    public static void w(String TAG, String msg) {
        emit(Log.WARN, TAG, msg);
    }

    public static void e(String TAG, String msg) {
        emit(Log.ERROR, TAG, msg);
    }

    /**
     * 日志统一出口（SPEC-SDK-LOG-PULL-001 R2）。
     * <p>
     * “是否输出 logcat”与“是否留存”是两个互相独立的判定，各自只看自己的条件：
     * logcat 由 {@link #LEVEL} 决定；留存只看日志自身级别（INFO 及以上），与 logEnabled/LEVEL 无关。
     * 两者皆否时直接返回，不取栈；任一为是才取栈一次，再分别输出到 logcat 与交给留存存储。
     */
    private static void emit(int priority, String tag, String msg) {
        boolean toLogcat = SdkLogGate.shouldPrintLogcat(LEVEL, priority);
        boolean toRetain = SdkLogGate.shouldRetain(priority);
        if (!toLogcat && !toRetain) {
            return;
        }
        String logWithLink = getLogWithLink(msg);
        if (toLogcat) {
            printer.print(priority, tag, logWithLink);
        }
        if (toRetain) {
            SdkLogStore.submit(priority, tag, logWithLink);
        }
    }

    /**
     * logcat 输出出口，便于 JVM 单测替换（默认直接输出到 android.util.Log）。
     */
    interface LogcatPrinter {
        void print(int priority, String tag, String msg);
    }

    private static final LogcatPrinter DEFAULT_PRINTER = new LogcatPrinter() {
        @Override
        public void print(int priority, String tag, String msg) {
            LogWrapperLoop(priority, tag, msg);
        }
    };

    /** 仅供测试替换。 */
    static volatile LogcatPrinter printer = DEFAULT_PRINTER;

    /** 仅供测试：恢复默认 logcat 输出出口。 */
    static void resetPrinterForTest() {
        printer = DEFAULT_PRINTER;
    }

    /** 取栈次数计数，仅供测试断言“两个判定皆否时不取栈”。 */
    static final AtomicInteger stackCaptureCount = new AtomicInteger(0);

    //Maximum length of Log output
    private static final int LOG_MAX_LENGTH = 2000;//2000

    private static String getLogWithLink(String msg) {
        stackCaptureCount.incrementAndGet();
        StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
        StackTraceElement caller = findCaller(stackTrace);
        if (caller == null) {
            return msg;
        }
        String className = caller.getFileName();
        String methodName = caller.getMethodName();
        int lineNumber = caller.getLineNumber();
        methodName = methodName.substring(0, 1).toUpperCase(Locale.getDefault()) + methodName.substring(1);
        return "[ (" + className + ":" + lineNumber + ")#" + methodName + " ] " +
                msg;
    }

    /**
     * 找到真实调用者：跳过 JVM/ART 的取栈帧（Thread、VMStack）与 LogUtil 自身的帧。
     * JVM 与 Android 的栈首部帧数不同，按类名跳过比写死下标更稳，保证调用点始终指向调用 LogUtil 的代码。
     */
    private static StackTraceElement findCaller(StackTraceElement[] stackTrace) {
        String self = LogUtil.class.getName();
        for (StackTraceElement element : stackTrace) {
            String cls = element.getClassName();
            if (cls.equals(self) || cls.equals("java.lang.Thread") || cls.equals("dalvik.system.VMStack")) {
                continue;
            }
            return element;
        }
        return null;
    }

    /**
     * Log printing with links
     */
//    private static void logWithLink(int logPriority, String TAG, String msg) {
//
//        LogWrapperLoop(logPriority, TAG, logStr);
//    }

    /**
     * Loop print log, solve the problem of msg being too long and not printing
     */
    @SuppressWarnings("DanglingJavadoc")
    private static void LogWrapperLoop(int logPriority, String TAG, String msg) {
        int msgLength = msg.length();
        /**
         * adb  lgh=3
         *  ^
         *  |   index=1
         * print a
         */
        int index = 0;//Position of output character
        while (index < msgLength) {
            if (index + LOG_MAX_LENGTH > msgLength) {
                LogWrapper(logPriority, TAG, msg.substring(index, msgLength));
            } else {
                LogWrapper(logPriority, TAG, msg.substring(index, index + LOG_MAX_LENGTH));
            }
            index += LOG_MAX_LENGTH;
        }
    }

    private static void LogWrapper(int logPriority, String TAG, String msg) {
        switch (logPriority) {
            case Log.VERBOSE:
                Log.v(TAG, (msg));
                break;
            case Log.DEBUG:
                Log.d(TAG, (msg));
                break;
            case Log.INFO:
                Log.i(TAG, (msg));
                break;
            case Log.WARN:
                Log.w(TAG, (msg));
                break;
            case Log.ERROR:
                Log.e(TAG, (msg));
                break;
            default:
                break;
        }
    }


}


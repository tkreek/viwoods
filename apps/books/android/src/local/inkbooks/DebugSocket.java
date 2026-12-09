package local.inkbooks;

import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.util.Log;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Answers "pid\n" on the abstract socket @inkbooks_pid, for tablets whose ADB has no shell
 * (iFlytek AINOTE): the WebView's DevTools socket is named webview_devtools_remote_<pid>,
 * so the pid is needed to forward to it. From the computer:
 *
 *   adb forward tcp:9334 localabstract:inkbooks_pid && nc -q1 localhost 9334
 *   adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>
 *
 * Only the process id is exposed (any app can read that); the DevTools socket itself is
 * the WebView's, open because the page is debuggable.
 */
final class DebugSocket {
    private static boolean started;

    static synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        Thread t = new Thread(() -> {
            try (LocalServerSocket server = new LocalServerSocket("inkbooks_pid")) {
                byte[] pid = (android.os.Process.myPid() + "\n").getBytes(StandardCharsets.US_ASCII);
                while (true) {
                    try (LocalSocket s = server.accept(); OutputStream out = s.getOutputStream()) {
                        out.write(pid);
                    } catch (Exception e) {
                        Log.w(MainActivity.TAG, "debug socket", e);
                    }
                }
            } catch (Exception e) {
                Log.w(MainActivity.TAG, "no debug socket", e);
            }
        }, "debug-socket");
        t.setDaemon(true);
        t.start();
    }
}

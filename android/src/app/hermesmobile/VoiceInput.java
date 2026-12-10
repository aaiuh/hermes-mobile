/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.media.MediaRecorder;
import android.widget.EditText;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * 语音输入：录音 → 上传网关转写 → 结果填进输入框。
 *
 * 为什么不用 Android 自带的 SpeechRecognizer：
 * 那个要依赖 Google 服务或厂商语音包，国产 ROM 上经常不可用、也常需要联网到厂商服务器。
 * 走网关的 /api/audio/transcribe 则和 WebApp 用的是同一条链路，识别的模型与语言习惯一致。
 *
 * 前置条件：网关 config.yaml 里 `stt.enabled: true`。没开时网关会返回明确原因，
 * 这里原样透传给用户，而不是显示笼统的「识别失败」。
 */
final class VoiceInput {

    interface Host {
        Activity activity();

        /** 输入框；转写结果追加到这里。 */
        EditText input();

        void bg(Runnable task);

        void ui(Runnable task);

        void toast(String text);

        void toastLong(String text);

        /** 是否正在录音（界面据此显示状态）。 */
        void setRecording(boolean recording);

        app.hermesmobile.core.HermesClient client();

        float fontScale();
    }

    private final Host host;
    private MediaRecorder recorder;
    private File tempFile;
    /**
     * 手指是否已经松开。
     *
     * 长按判定有几百毫秒延迟，常出现「先 ACTION_UP、后 onLongClick」的顺序：
     * 那种情况下不能继续录，否则会一直录到用户下次操作。start() 会检查它。
     */
    private boolean released;
    /** 最短录音时长：太短必然是误触，直接丢弃，省一次上传。 */
    private long recordStartedAt;
    /** 正在等系统麦克风授权框的结果。 */
    private boolean awaitingPermission;

    VoiceInput(Host host) {
        this.host = host;
    }

    /** 当前是否正在录音。 */
    boolean isRecording() {
        return recorder != null;
    }

    /** 开始录音；没有权限会先请求。 */
    void start() {
        released = false;
        if (recorder != null) return;
        Activity act = host.activity();
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            // 弹系统授权框期间手指必然已松开，系统也不会再派发那次 ACTION_UP。
            // 记一笔，等回调时按「是否还按着」决定要不要继续录。
            awaitingPermission = true;
            act.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        try {
            tempFile = new File(act.getCacheDir(), "voice_" + System.currentTimeMillis() + ".m4a");
            MediaRecorder r = new MediaRecorder();
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            // MPEG_4 + AAC：安卓原生支持，体积小；网关侧不挑容器，只认 MIME
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioSamplingRate(16000);
            r.setAudioEncodingBitRate(32000);
            r.setOutputFile(tempFile.getAbsolutePath());
            r.prepare();
            r.start();
            recorder = r;
            recordStartedAt = System.currentTimeMillis();
            host.setRecording(true);
            // 按下判定晚于手指抬起：立刻收尾，别录到下一次操作
            if (released) {
                host.ui(this::stopAndTranscribe);
            }
        } catch (Exception e) {
            releaseQuietly();
            // 必须复原：否则输入框会一直停在录音态的红色边框，看起来像卡住
            host.setRecording(false);
            host.toastLong("无法开始录音：" + e.getMessage());
        }
    }

    /** 手指松开（可能早于真正开始录音，用 released 记住）。 */
    void release() {
        released = true;
        awaitingPermission = false;
        if (recorder != null) stopAndTranscribe();
    }

    void stopAndTranscribe() {
        if (recorder == null) return;
        long held = System.currentTimeMillis() - recordStartedAt;
        boolean ok = false;
        try {
            recorder.stop();
            ok = true;
        } catch (RuntimeException e) {
            // 录得太短时 stop() 会抛，忽略并丢弃这个文件
            HermesClientLog("录音过短，已丢弃");
        } finally {
            releaseQuietly();
            host.setRecording(false);
        }
        if (!ok || tempFile == null || !tempFile.exists() || tempFile.length() < 1024 || held < 600) {
            deleteTemp();
            host.toast("按住输入框说话，松开后识别");
            return;
        }
        final File f = tempFile;
        tempFile = null;
        host.toast("识别中…");
        host.bg(() -> {
            try {
                byte[] bytes = readFile(f);
                String text = host.client().transcribe(bytes, "audio/mp4");
                f.delete();
                final String out = text == null ? "" : text.trim();
                host.ui(() -> {
                    if (out.isEmpty()) {
                        host.toast("没有识别到内容");
                        return;
                    }
                    EditText input = host.input();
                    if (input == null) return;
                    String cur = input.getText().toString();
                    input.setText(ContentFormat.mergeSharedText(cur, out));
                    input.setSelection(input.getText().length());
                    host.toast("已转写");
                });
            } catch (Exception e) {
                f.delete();
                final String msg = e.getMessage() == null ? "语音识别失败" : e.getMessage();
                host.ui(() -> host.toastLong(msg));
            }
        });
    }

    /** 权限回调。 */
    void onPermissionResult(int requestCode, int[] grantResults) {
        if (requestCode != REQ_AUDIO) return;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        boolean stillHeld = awaitingPermission && !released;
        awaitingPermission = false;
        if (!granted) {
            host.toast("没有麦克风权限，无法语音输入");
            return;
        }
        if (stillHeld) {
            start();                       // 用户一直按着：接着录
        } else {
            host.toast("已允许麦克风，按住输入框说话即可");
        }
    }

    private void releaseQuietly() {
        if (recorder != null) {
            try {
                recorder.release();
            } catch (Exception ignored) {
            }
            recorder = null;
        }
    }

    private void deleteTemp() {
        if (tempFile != null) {
            tempFile.delete();
            tempFile = null;
        }
    }

    private static byte[] readFile(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            return buf;
        }
    }

    private static void HermesClientLog(String msg) {
        app.hermesmobile.core.HermesClient.log("VoiceInput: " + msg);
    }

    private static final int REQ_AUDIO = 2001;
}

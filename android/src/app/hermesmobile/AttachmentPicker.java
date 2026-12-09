/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.hermesmobile.core.HermesClient;

/** 附件选择、上传、压缩、剪贴板、chip 与图片预览；不参与卡片容器逻辑。 */
final class AttachmentPicker {

    private final CardHost.ThemeHost theme;
    private final CardHost.ClientHost session;
    private final CardHost.PanelHost panel;
    private final CardHost.UiActions actions;

    private final List<Map<String, Object>> pending = new ArrayList<>();
    private final Map<String, Uri> uriByPath = new java.util.LinkedHashMap<>();
    private final List<String> attachedImages = new ArrayList<>();
    private final ImagePreviewer images;
    private final SentImageStore sentImages;
    private LinearLayout chipRow;
    private int batchUploading;

    AttachmentPicker(CardHost.ThemeHost theme, CardHost.ClientHost session,
                     CardHost.PanelHost panel, CardHost.UiActions actions) {
        this.theme = theme;
        this.session = session;
        this.panel = panel;
        this.actions = actions;
        this.images = new ImagePreviewer(theme, actions);
        this.sentImages = new SentImageStore(theme);
    }

    LinearLayout buildChipRow() {
        chipRow = new LinearLayout(theme.context());
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(theme.dp(4), 0, theme.dp(4), theme.dp(8));
        chipRow.setVisibility(View.GONE);
        return chipRow;
    }

    ImagePreviewer images() { return images; }
    SentImageStore sentImages() { return sentImages; }

    List<Map<String, Object>> pending() { return pending; }
    Map<String, Uri> uris() { return uriByPath; }
    void clearPending() { pending.clear(); }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }
    // ================= 附件选择 / 上传 / 压缩 / chip / 图片预览 =================

    private static final int REQ_IMAGE = 1001;
    private static final int REQ_FILE = 1002;

    void onActivityResult(int req, int res, Intent data) {
        if (res != Activity.RESULT_OK || data == null) return;
        final boolean image = req == REQ_IMAGE;

        // 只要带了 EXTRA_ALLOW_MULTIPLE，很多相册/文件选择器即使只选一张也把结果放在
        // ClipData 里，getData() 直接是 null —— 所以先读 ClipData，数量 1 也走这条。
        List<Uri> picked = new ArrayList<>();
        if (data.getClipData() != null) {
            android.content.ClipData cd = data.getClipData();
            for (int k = 0; k < cd.getItemCount(); k++) {
                Uri u = null;
                try {
                    u = cd.getItemAt(k).getUri();
                } catch (Exception ignored) {
                }
                if (u != null) picked.add(u);
            }
        }
        if (picked.isEmpty() && data.getData() != null) picked.add(data.getData());
        if (picked.isEmpty()) {
            actions.toastLong("选择器没返回文件，再试一次");
            return;
        }
        if (picked.size() == 1) {
            uploadAttachment(picked.get(0), image);
            return;
        }
        actions.toast("上传 " + picked.size() + " 个附件…");
        batchUploading = picked.size();
        for (Uri u : picked) uploadAttachment(u, image);
        theme.ui().postDelayed(() -> batchUploading = 0, 30000);   // 兜底复位
    }

    void pickAttachment() {
        if (session.currentSid() == null) {
            actions.toast("先新建一个会话再发附件");
            return;
        }
        Dialogs.list(theme.activity(), "添加附件", new String[]{
                "图片（相册 / 相机）",
                "文件",
                "粘贴剪贴板图片",
                "附加 URL",
                "引用服务器路径",
                "提示词片段"
        }, which -> {
            if (which == 0) {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("image/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);   // 相册里一次挑多张
                theme.activity().startActivityForResult(i, REQ_IMAGE);
            } else if (which == 1) {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("*/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                theme.activity().startActivityForResult(i, REQ_FILE);
            } else if (which == 2) {
                pasteClipboardImage();
            } else if (which == 3) {
                Dialogs.input(theme.activity(), "附加 URL（Hermes 会抓取该页面当上下文）", "https://", text -> {
                    String u = text == null ? "" : text.trim();
                    if (u.isEmpty()) return;
                    if (!u.startsWith("http://") && !u.startsWith("https://")) {
                        actions.toast("URL 要带 http:// 或 https://");
                        return;
                    }
                    insertText("@url:" + u);
                });
            } else if (which == 4) {
                Dialogs.list(theme.activity(), "引用服务器上的路径", new String[]{
                        "引用文件  @file:",
                        "引用文件夹  @folder:"
                }, kind -> {
                    final String prefix = kind == 0 ? "@file:" : "@folder:";
                    Dialogs.input(theme.activity(), "填服务器上的绝对路径（例 /home/user/docs）", "/", text -> {
                        String path = text == null ? "" : text.trim();
                        if (path.isEmpty()) return;
                        insertText(prefix + path);
                    });
                });
            } else if (which == 5) {
                Dialogs.list(theme.activity(), "提示词片段", new String[]{
                        "继续",
                        "详细解释这段代码",
                        "总结上面的内容",
                        "用中文回答",
                        "给出可执行的步骤"
                }, idx -> {
                    String[] snips = {
                            "继续",
                            "详细解释这段代码，逐段说明它在做什么",
                            "总结上面的内容，用要点列出",
                            "用中文回答",
                            "给出可执行的步骤，每步写清楚命令"
                    };
                    insertText(snips[idx]);
                });
            }
        });
    }


    /** 把文字插到输入框末尾（URL / 路径引用 / 片段共用）。 */
    void insertText(String s) {
        if (s == null || panel.input() == null) return;
        String cur = panel.input().getText().toString();
        if (!cur.isEmpty() && !cur.endsWith(" ") && !cur.endsWith("\n")) cur += " ";
        panel.input().setText(cur + s);
        panel.input().setSelection(panel.input().getText().length());
    }


    /** 读系统剪贴板里的图片，走和相册一样的上传路径。 */
    void pasteClipboardImage() {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) theme.context().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            if (cm == null || cm.getPrimaryClip() == null || cm.getPrimaryClip().getItemCount() == 0) {
                actions.toast("剪贴板是空的");
                return;
            }
            android.content.ClipData.Item item = cm.getPrimaryClip().getItemAt(0);
            Uri uri = item.getUri();
            if (uri == null && item.getIntent() != null) uri = item.getIntent().getData();
            if (uri == null) {
                actions.toast("剪贴板里没有图片（先在相册里复制一张）");
                return;
            }
            uploadAttachment(uri, true);
        } catch (Exception e) {
            actions.toastLong("读剪贴板失败：" + e.getMessage());
        }
    }


    void uploadAttachment(final Uri uri, final boolean image) {
        final String sid = session.currentSid();
        if (sid == null) return;
        if (batchUploading == 0) actions.toast("上传中…");
        actions.bg(() -> {
            try {
                byte[] bytes = readAll(uri);
                String name = displayName(uri);
                String mime = theme.context().getContentResolver().getType(uri);
                if (image) {
                    String ext = "";
                    int dot = name.lastIndexOf('.');
                    if (dot >= 0) ext = name.substring(dot).toLowerCase(Locale.US);
                    // 手机原图常有 3–8MB，公网反代默认 body 上限 1MB 会直接 413 → 先在本地压到 ~千 KB 内
                    byte[] imgBytes = bytes;
                    String imgName = name;
                    String imgMime = mime == null ? "image/png" : mime;
                    byte[] smaller = compressImage(bytes, 1600, 85);
                    if (smaller != null && smaller.length > 0 && smaller.length < bytes.length) {
                        imgBytes = smaller;
                        imgName = stripExt(name) + ".jpg";
                        imgMime = "image/jpeg";
                    }
                    Map<String, Object> out = null;
                    String httpErr = null;
                    try {
                        out = session.client().uploadImage(imgBytes, imgName, imgMime, session.profile());
                    } catch (Exception e) {
                        httpErr = e.getMessage();
                        HermesClient.log("HTTP 上传失败: " + httpErr + "，回退 WS attach");
                    }
                    if (out == null || str(out.get("path"), "").isEmpty()) {
                        try {
                            out = session.client().attachImage(sid, imgBytes, imgName, ext);
                        } catch (Exception first) {
                            HermesClient.log("attach 失败(" + first.getMessage() + ")，resume 后重试");
                            try {
                                session.client().resume(sid, session.profile());
                                out = session.client().attachImage(sid, imgBytes, imgName, ext);
                            } catch (Exception second) {
                                throw new Exception("HTTP: " + httpErr + " / WS: " + second.getMessage());
                            }
                        }
                    }
                    final String path = str(out.get("path"), "");
                    final String mimeOut = str(out.get("mime_type"),
                            str(out.get("mime"), imgMime));
                    final String chipName = imgName;
                    final Map<String, Object> att = new java.util.LinkedHashMap<>();
                    if (!path.isEmpty()) {
                        att.put("path", path);
                        att.put("mime", mimeOut);
                    }
                    theme.ui().post(() -> {
                        if (!att.isEmpty()) {
                            pending.add(att);
                            String p0 = str(att.get("path"), "");
                            if (!p0.isEmpty()) uriByPath.put(p0, uri);
                        }
                        addChip(chipName, true, uri, att.isEmpty() ? null : att);
                    });
                } else {
                    // 非图片走 HTTP multipart（/api/chat/file-upload）。
                    // 原来的 file.attach 是 WS 方法，当前网关不支持（unknown method），实测必失败。
                    Map<String, Object> out = session.client().uploadFile(
                            bytes, name, mime, session.profile());
                    final String path = str(out.get("path"), "");
                    final String mimeOut = str(out.get("mime_type"), mime);
                    final long size = (long) ContentFormat.num(out.get("size"));
                    final Map<String, Object> att = new java.util.LinkedHashMap<>();
                    if (!path.isEmpty()) {
                        att.put("path", path);
                        att.put("mime", mimeOut);
                    }
                    final String chipName = name;
                    theme.ui().post(() -> {
                        addChip(chipName, false, null, att.isEmpty() ? null : att);
                        if (att.isEmpty()) {
                            actions.toast("上传成功但没拿到路径，无法附加");
                        } else {
                            HermesClient.log("文件已上传 " + path + " (" + size + "B)");
                        }
                    });
                }
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "附件失败" : e.getMessage();
                theme.ui().post(() -> {
                    actions.addSystemMessage("附件失败：" + msg, true);
                    actions.toastLong("附件失败：" + msg);
                });
            }
        });
    }


    byte[] readAll(Uri uri) throws Exception {
        try (InputStream in = theme.context().getContentResolver().openInputStream(uri)) {
            if (in == null) throw new Exception("读不到文件");
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(chunk)) > 0) {
                total += n;
                if (total > 24 * 1024 * 1024) throw new Exception("文件超过 24MB");
                buf.write(chunk, 0, n);
            }
            return buf.toByteArray();
        }
    }


    /** 压缩成 JPEG：长边 ≤ maxDim；失败返回 null（调用方保留原图）。 */
    byte[] compressImage(byte[] src, int maxDim, int quality) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(src, 0, src.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(src, 0, src.length, opts);
            if (bmp == null) return null;
            int w = bmp.getWidth(), h = bmp.getHeight();
            float scale = Math.min(1f, (float) maxDim / Math.max(w, h));
            if (scale < 1f) {
                android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(
                        bmp, Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)), true);
                if (scaled != bmp) bmp.recycle();
                bmp = scaled;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, out);
            bmp.recycle();
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }


    static String stripExt(String name) {
        if (name == null) return "image";
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }


    String displayName(Uri uri) {
        String name = null;
        try (Cursor c = theme.context().getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        if (name == null || name.isEmpty()) {
            String p = uri.getLastPathSegment();
            name = p == null ? "upload.bin" : p.substring(p.lastIndexOf('/') + 1);
        }
        return name;
    }


    void addChip(String name, boolean image, Uri uri, Map<String, Object> att) {
        attachedImages.add(name);
        LinearLayout chip = new LinearLayout(theme.context());
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(theme.dp(8), theme.dp(4), theme.dp(8), theme.dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.colorRaised());
        bg.setCornerRadius(theme.dp(12));
        chip.setBackground(bg);

        if (image && uri != null) {
            android.widget.ImageView iv = new android.widget.ImageView(theme.context());
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            GradientDrawable ib = new GradientDrawable();
            ib.setColor(TdUi.BORDER);
            ib.setCornerRadius(theme.dp(8));
            iv.setBackground(ib);
            chip.addView(iv, new LinearLayout.LayoutParams(theme.dp(40), theme.dp(40)));
            images.loadThumb(uri, iv);
            final Uri previewUri = uri;
            final String previewName = name;
            iv.setOnClickListener(v -> images.showImagePreview(previewUri, previewName));
        }

        TextView label = new TextView(theme.context());
        label.setText(name);
        label.setTextColor(theme.colorText());
        label.setTextSize(TdUi.FONT_XS);
        label.setMaxWidth(theme.dp(170));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        label.setPadding(theme.dp(8), 0, theme.dp(8), 0);
        chip.addView(label);

        // 删除按钮：14dp 关闭图标 + 32dp 热区（以前这里 setVisibility(GONE)，等于没有删除入口）
        FrameLayout close = new FrameLayout(theme.context());
        View closeIcon = TdIcon.view(theme.context(), TdIcon.CLOSE, 14, theme.colorMuted());
        FrameLayout.LayoutParams cip = new FrameLayout.LayoutParams(theme.dp(14), theme.dp(14));
        cip.gravity = Gravity.CENTER;
        close.addView(closeIcon, cip);
        close.setBackground(TdUi.pressed(theme.context(), Color.TRANSPARENT, TdUi.RADIUS_SM));
        close.setOnClickListener(v -> {
            chipRow.removeView(chip);
            if (att != null) pending.remove(att);
            attachedImages.remove(name);
            if (chipRow.getChildCount() == 0) chipRow.setVisibility(View.GONE);
        });
        chip.addView(close, new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = theme.dp(8);
        chipRow.addView(chip, lp);
        chipRow.setVisibility(View.VISIBLE);
    }


    void clearChips() {
        chipRow.removeAllViews();
        chipRow.setVisibility(View.GONE);
        attachedImages.clear();
        uriByPath.clear();
    }



}

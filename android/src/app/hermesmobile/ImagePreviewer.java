/*
 * Hermes Mobile — Hermes Agent 安卓原生客户端
 * Copyright (c) 2026 aaiuh
 *
 * 本项目以 MIT 许可证发布，详见根目录 LICENSE 文件。
 */
package app.hermesmobile;

import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 图片/缩略图/全屏查看与 data URI、本地文件解码。 */
final class ImagePreviewer {

    private final CardHost.ThemeHost theme;
    private final CardHost.UiActions actions;

    ImagePreviewer(CardHost.ThemeHost theme, CardHost.UiActions actions) {
        this.theme = theme;
        this.actions = actions;
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }
    /** 全屏看图（缩略图预览、已发图片、历史图都走这一个）。 */
    interface BitmapLoader {
        android.graphics.Bitmap load();
    }

    void showImageViewer(String title, final BitmapLoader loader) {
        final android.app.Dialog dlg = new android.app.Dialog(theme.context(),
                android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        FrameLayout box = new FrameLayout(theme.context());
        box.setBackgroundColor(TdUi.alpha(0x000000, 0.94f));

        final android.widget.ImageView big = new android.widget.ImageView(theme.context());
        big.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        box.addView(big, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView hint = new TextView(theme.context());
        final String head = title == null || title.isEmpty() ? "" : title + "\n";
        hint.setText(head + "加载中…　点任意处关闭");
        hint.setTextColor(TdUi.TEXT_SECONDARY);
        hint.setTextSize(TdUi.FONT_XS);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.BOTTOM;
        hlp.bottomMargin = theme.dp(36);
        box.addView(hint, hlp);

        box.setOnClickListener(v -> dlg.dismiss());
        dlg.setOnShowListener(x -> big.setOnClickListener(v -> dlg.dismiss()));
        dlg.setContentView(box);
        dlg.show();

        actions.bg(() -> {
            android.graphics.Bitmap bmp = null;
            try {
                bmp = loader.load();
            } catch (Throwable ignored) {
            }
            final android.graphics.Bitmap out = bmp;
            theme.ui().post(() -> {
                if (out != null) {
                    big.setImageBitmap(out);
                    hint.setText(head + "点任意处关闭");
                } else {
                    hint.setText(head + "图片打开失败　点任意处关闭");
                }
            });
        });
    }


    void showImagePreview(final Uri uri, final String name) {
        showImageViewer(name, () -> decodeUri(uri, 1600));
    }


    /** 后台解码缩略图（长边 200），避免大图拽在主线程。 */
    void loadThumb(final Uri uri, final android.widget.ImageView iv) {
        loadImage(uri, iv, 200);
    }


    /** 按目标最大边解码（缩略图 200、大图 1600），避免原图 8MP 直接 OOM。 */
    void loadImage(final Uri uri, final android.widget.ImageView iv, final int maxDim) {
        actions.bg(() -> {
            final android.graphics.Bitmap out = decodeUri(uri, maxDim);
            if (out != null) theme.ui().post(() -> iv.setImageBitmap(out));
        });
    }


    /** 按目标长边解码相册/文件的 Uri（同步版，调用方自己丢到后台线程）。 */
    android.graphics.Bitmap decodeUri(final Uri uri, final int maxDim) {
        try {
            android.graphics.BitmapFactory.Options b = new android.graphics.BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            try (InputStream in = theme.context().getContentResolver().openInputStream(uri)) {
                android.graphics.BitmapFactory.decodeStream(in, null, b);
            }
            int sample = 1;
            while (Math.max(b.outWidth / sample, b.outHeight / sample) > maxDim) sample *= 2;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            try (InputStream in = theme.context().getContentResolver().openInputStream(uri)) {
                return android.graphics.BitmapFactory.decodeStream(in, null, o);
            }
        } catch (Exception e) {
            return null;
        }
    }


    /** 点缩略图：全屏看大图，点任意处或返回键关闭。 */
    void showImageFull(final Uri uri) {
        if (uri == null) return;
        showImageViewer(null, () -> decodeUri(uri, 1600));
    }



    /** 从消息内容里挖出内联图片（data URI 或 http(s) URL）。 */
    List<String> imageUrlsOf(Object content) {
        List<String> out = new ArrayList<>();
        if (!(content instanceof List)) return out;
        for (Object o : (List<?>) content) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> part = (Map<?, ?>) o;
            Object type = part.get("type");
            if (!(type instanceof String)) continue;
            String ty = (String) type;
            if (!"image_url".equals(ty) && !"input_image".equals(ty) && !"image".equals(ty)) continue;
            Object iu = part.get("image_url");
            String url = null;
            if (iu instanceof Map) url = str(((Map<?, ?>) iu).get("url"), "");
            else if (iu instanceof String) url = (String) iu;
            if (url == null || url.isEmpty()) continue;
            if (url.startsWith("data:image/") || url.startsWith("http://") || url.startsWith("https://")) {
                out.add(url);
            }
        }
        return out;
    }


    /** 内联图片解码成位图（按最长边缩放，避免大图撑爆内存）。 */
    android.graphics.Bitmap decodeDataUri(String dataUri, int maxDim) {
        try {
            int comma = dataUri.indexOf(',');
            if (comma < 0) return null;
            byte[] bytes = android.util.Base64.decode(
                    dataUri.substring(comma + 1), android.util.Base64.DEFAULT);
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (Exception e) {
            return null;
        }
    }


    void loadDataUriThumb(final String dataUri, final android.widget.ImageView iv) {
        actions.bg(() -> {
            final android.graphics.Bitmap bmp = decodeDataUri(dataUri, 320);
            if (bmp != null) theme.ui().post(() -> iv.setImageBitmap(bmp));
        });
    }


    void showDataUriFull(final String dataUri) {
        showImageViewer(null, () -> decodeDataUri(dataUri, 1600));
    }



    android.graphics.Bitmap decodeLocal(String path, int maxDim) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(path, bounds);
            int sample = 1;
            if (bounds.outWidth > 0) {
                while (Math.max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 2) sample *= 2;
            }
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeFile(path, o);
        } catch (Exception e) {
            return null;
        }
    }


    void loadLocalThumb(final String path, final android.widget.ImageView iv) {
        actions.bg(() -> {
            final android.graphics.Bitmap bmp = decodeLocal(path, 320);
            if (bmp != null) theme.ui().post(() -> iv.setImageBitmap(bmp));
        });
    }


    void showLocalImageFull(final String path) {
        showImageViewer(null, () -> decodeLocal(path, 1600));
    }



}

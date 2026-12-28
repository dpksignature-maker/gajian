package com.dpktech.gajian;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {

    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private static final int REQ_FILE = 7;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Intent waFallback;
    private String waFallbackMsg;
    private long waSentAt, waPausedAt;
    private boolean waPaused;

    private void armFallback(Intent fallback, String msg) {
        waFallback = fallback;
        waFallbackMsg = msg;
        waSentAt = SystemClock.elapsedRealtime();
        waPaused = false;
        // Kalau dalam 2 detik WhatsApp tidak tampil sama sekali, pakai cara cadangan
        ui.postDelayed(() -> { if (waFallback != null && !waPaused) runFallback(); }, 2000);
    }

    private void runFallback() {
        Intent f = waFallback;
        String msg = waFallbackMsg;
        waFallback = null;
        if (f == null) return;
        try {
            startActivity(f);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Gagal membuka WhatsApp: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (waFallback != null) { waPaused = true; waPausedAt = SystemClock.elapsedRealtime(); }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (waFallback == null) return;
        long now = SystemClock.elapsedRealtime();
        if (waPaused && now - waPausedAt < 2500) {
            // WhatsApp terbuka lalu langsung tertutup: chat dengan nomor ini tidak bisa dibuka langsung
            runFallback();
        } else if (now - waSentAt > 2500) {
            waFallback = null;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);

        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("file".equals(scheme)) return false;
                openExternal(uri);
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = callback;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                try {
                    startActivityForResult(Intent.createChooser(pick, "Pilih bukti transfer"), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    toast("Tidak ada aplikasi galeri");
                    return false;
                }
                return true;
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            web.loadUrl("file:///android_asset/www/index.html");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_FILE || fileCb == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null && data.getData() != null) result = new Uri[]{data.getData()};
        fileCb.onReceiveValue(result);
        fileCb = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        // Biarkan halaman menangani tombol kembali (tutup dialog / pindah tab / animasi keluar)
        web.evaluateJavascript("window.gajianBack ? window.gajianBack() : 'exit'", value -> {
            if (value == null || value.contains("exit")) finish();
        });
    }

    private void shareChooser(Uri uri, String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("image/jpeg");
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.putExtra(Intent.EXTRA_TEXT, text);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent c = Intent.createChooser(i, "Kirim slip gaji");
        c.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(c);
    }

    private void openExternal(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            toast("Tidak ada aplikasi untuk membuka tautan ini");
        }
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    private static byte[] decode(String dataUrlOrBase64) {
        String b64 = dataUrlOrBase64;
        int comma = b64.indexOf(',');
        if (b64.startsWith("data:") && comma > 0) b64 = b64.substring(comma + 1);
        return Base64.decode(b64, Base64.DEFAULT);
    }

    private static String safeName(String name) {
        String n = name == null ? "Slip Gaji.jpg" : name.replaceAll("[^\\p{L}\\p{N} ._-]", "");
        if (!n.toLowerCase().endsWith(".jpg")) n = n + ".jpg";
        return n;
    }

    private File writeCache(byte[] bytes, String name) throws Exception {
        File dir = new File(getCacheDir(), "slip");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("Folder sementara gagal dibuat");
        File f = new File(dir, safeName(name));
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
        }
        return f;
    }

    private File writeCacheAny(byte[] bytes, String name) throws Exception {
        File dir = new File(getCacheDir(), "slip");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("Folder sementara gagal dibuat");
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
        }
        return f;
    }

    private boolean saveToGallery(byte[] bytes, String name) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, safeName(name));
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Gajian");
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return false;
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) return false;
                    out.write(bytes);
                }
            } else {
                File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Gajian");
                if (!dir.exists() && !dir.mkdirs()) return false;
                try (FileOutputStream out = new FileOutputStream(new File(dir, safeName(name)))) {
                    out.write(bytes);
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private class Bridge {

        @JavascriptInterface
        public boolean saveJpg(String data, String name) {
            boolean ok = saveToGallery(decode(data), name);
            toast(ok ? "Slip tersimpan di Galeri › Pictures/Gajian" : "Gagal menyimpan slip");
            return ok;
        }

        @JavascriptInterface
        public void sendWa(String data, String name, String phone, String text) {
            final byte[] bytes;
            final File f;
            try {
                bytes = decode(data);
                f = writeCache(bytes, name);
            } catch (Exception e) {
                toast("Gagal menyiapkan slip: " + e.getMessage());
                return;
            }
            final String digits = phone == null ? "" : phone.replaceAll("\\D", "");
            runOnUiThread(() -> {
                try {
                    Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f);
                    for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
                        Intent base = new Intent(Intent.ACTION_SEND);
                        base.setType("image/jpeg");
                        base.putExtra(Intent.EXTRA_STREAM, uri);
                        base.putExtra(Intent.EXTRA_TEXT, text);
                        base.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        base.setPackage(pkg);
                        Intent direct = new Intent(base);
                        if (!digits.isEmpty()) direct.putExtra("jid", digits + "@s.whatsapp.net");
                        try {
                            startActivity(direct);
                            Toast.makeText(MainActivity.this, "Membuka WhatsApp…", Toast.LENGTH_SHORT).show();
                            armFallback(base, "Pilih kontak +" + digits + " di WhatsApp, lalu kirim");
                            return;
                        } catch (ActivityNotFoundException ignored) {
                        }
                    }
                    Toast.makeText(MainActivity.this, "WhatsApp tidak ditemukan, pilih aplikasi lain", Toast.LENGTH_LONG).show();
                    shareChooser(uri, text);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal membuka WhatsApp: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void shareImage(String data, String name, String text) {
            final File f;
            try {
                f = writeCache(decode(data), name);
            } catch (Exception e) {
                toast("Gagal menyiapkan slip: " + e.getMessage());
                return;
            }
            runOnUiThread(() -> {
                try {
                    Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f);
                    shareChooser(uri, text);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal membagikan: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void openUrl(String url) {
            runOnUiThread(() -> openExternal(Uri.parse(url)));
        }

        @JavascriptInterface
        public void saveFile(String text, String name, String mime) {
            String fn = name == null ? "Rekap Gaji.csv" : name.replaceAll("[^\\p{L}\\p{N} ._-]", "");
            String type = mime == null ? "text/csv" : mime;
            try {
                byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, fn);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, type);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Gajian");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) throw new Exception("tidak bisa membuat file");
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new Exception("tidak bisa menulis file");
                        out.write(bytes);
                    }
                    toast("Rekap tersimpan di Download/Gajian/" + fn);
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Gajian");
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception("folder gagal dibuat");
                    File f = new File(dir, fn);
                    try (FileOutputStream out = new FileOutputStream(f)) { out.write(bytes); }
                    toast("Rekap tersimpan di " + f.getAbsolutePath());
                }
            } catch (Exception e) {
                toast("Gagal menyimpan rekap: " + e.getMessage());
            }
        }

        @JavascriptInterface
        public void saveBinary(String b64, String name, String mime) {
            String fn = name == null ? "Rekap Gaji.pdf" : name.replaceAll("[^\\p{L}\\p{N} ._-]", "");
            String type = mime == null ? "application/pdf" : mime;
            try {
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                Uri viewUri;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, fn);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, type);
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Gajian");
                    viewUri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (viewUri == null) throw new Exception("tidak bisa membuat file");
                    try (OutputStream out = getContentResolver().openOutputStream(viewUri)) {
                        if (out == null) throw new Exception("tidak bisa menulis file");
                        out.write(bytes);
                    }
                    toast("Tersimpan di Download/Gajian/" + fn);
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Gajian");
                    if (!dir.exists() && !dir.mkdirs()) throw new Exception("folder gagal dibuat");
                    File f = new File(dir, fn);
                    try (FileOutputStream out = new FileOutputStream(f)) { out.write(bytes); }
                    File c = writeCacheAny(bytes, fn);
                    viewUri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", c);
                    toast("Tersimpan di " + f.getAbsolutePath());
                }
                final Uri u = viewUri;
                runOnUiThread(() -> {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW);
                        i.setDataAndType(u, type);
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(i, "Buka rekap"));
                    } catch (Exception ignored) {
                    }
                });
            } catch (Exception e) {
                toast("Gagal menyimpan: " + e.getMessage());
            }
        }

        private java.util.ArrayList<Uri> writeAll(String dataJson, String namesJson) throws Exception {
            org.json.JSONArray d = new org.json.JSONArray(dataJson), n = new org.json.JSONArray(namesJson);
            java.util.ArrayList<Uri> uris = new java.util.ArrayList<>();
            for (int i = 0; i < d.length(); i++) {
                File f = writeCache(decode(d.getString(i)), n.optString(i, "Slip Gaji " + (i + 1) + ".jpg"));
                uris.add(FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", f));
            }
            return uris;
        }

        private Intent multiIntent(java.util.ArrayList<Uri> uris, String text) {
            Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.setType("image/jpeg");
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            i.putExtra(Intent.EXTRA_TEXT, text);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return i;
        }

        @JavascriptInterface
        public void sendWaMulti(String dataJson, String namesJson, String phone, String text) {
            final java.util.ArrayList<Uri> uris;
            try {
                uris = writeAll(dataJson, namesJson);
            } catch (Exception e) {
                toast("Gagal menyiapkan slip: " + e.getMessage());
                return;
            }
            final String digits = phone == null ? "" : phone.replaceAll("\\D", "");
            runOnUiThread(() -> {
                try {
                    for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
                        Intent base = multiIntent(uris, text);
                        base.setPackage(pkg);
                        Intent direct = new Intent(base);
                        if (!digits.isEmpty()) direct.putExtra("jid", digits + "@s.whatsapp.net");
                        try {
                            startActivity(direct);
                            Toast.makeText(MainActivity.this, "Membuka WhatsApp… (2 halaman)", Toast.LENGTH_SHORT).show();
                            armFallback(base, "Pilih kontak +" + digits + " di WhatsApp, lalu kirim");
                            return;
                        } catch (ActivityNotFoundException ignored) {
                        }
                    }
                    Intent c = Intent.createChooser(multiIntent(uris, text), "Kirim slip gaji");
                    c.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(c);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal membuka WhatsApp: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void shareImages(String dataJson, String namesJson, String text) {
            final java.util.ArrayList<Uri> uris;
            try {
                uris = writeAll(dataJson, namesJson);
            } catch (Exception e) {
                toast("Gagal menyiapkan slip: " + e.getMessage());
                return;
            }
            runOnUiThread(() -> {
                try {
                    Intent c = Intent.createChooser(multiIntent(uris, text), "Kirim slip gaji");
                    c.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(c);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Gagal membagikan: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(MainActivity.this::finish);
        }
    }
}

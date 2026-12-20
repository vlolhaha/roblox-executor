package com.roblox.client.executor;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

// HTTP helper gọi từ native (qua JNI) cho request / http_get / loadstring URL.
// Phải chạy trên thread nền - UI gọi nativeExecute ở thread nền nên OK.
public final class HttpBridge {
    private HttpBridge() {}

    // headers dạng "Key: Value\nKey2: Value2"; trả về "status\nbody"
    public static String request(String url, String method, String headers, String body)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method == null || method.isEmpty() ? "GET" : method);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        if (headers != null) {
            for (String line : headers.split("\n")) {
                int i = line.indexOf(':');
                if (i > 0) {
                    conn.setRequestProperty(line.substring(0, i).trim(), line.substring(i + 1).trim());
                }
            }
        }
        if (body != null && !body.isEmpty()) {
            conn.setDoOutput(true);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body.getBytes("UTF-8"));
            }
        }
        int status = conn.getResponseCode();
        InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (in != null) {
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            in.close();
        }
        conn.disconnect();
        return status + "\n" + buf.toString("UTF-8");
    }
}

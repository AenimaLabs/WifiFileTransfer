package com.aenimalabs.wififiletransfer.Model;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Locale;

public class MiniWifiFileServer {

    public interface ServerListener {
        void onServerError(String message);
    }

    private static final int BUFFER_SIZE = 16384; // 16 KB
    private final int port;
    private final File rootDir;
    private final ServerListener listener;

    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private Thread acceptThread;

    public MiniWifiFileServer(int port, File rootDir, ServerListener listener) {
        this.port = port;
        this.rootDir = rootDir;
        this.listener = listener;
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    serverSocket = new ServerSocket(port);
                    while (running) {
                        final Socket client = serverSocket.accept();
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                handleClient(client);
                            }
                        }, "WifiFileServer-Client").start();
                    }
                } catch (IOException e) {
                    if (running && listener != null) {
                        listener.onServerError("Error de red: " + e.getMessage());
                    }
                } finally {
                    stop();
                }
            }
        }, "WifiFileServer-Accept");
        acceptThread.start();
    }

    public synchronized void stop() {
        running = false;
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        serverSocket = null;
    }

    private void handleClient(Socket socket) {
        InputStream in = null;
        OutputStream out = null;
        try {
            socket.setSoTimeout(15000);
            in = new BufferedInputStream(socket.getInputStream(), BUFFER_SIZE);
            out = new BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE);

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }

            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                return;
            }
            String method = parts[0].toUpperCase(Locale.US);
            String fullTarget = parts[1];

            int contentLength = 0;
            String contentTypeHeader = "";
            String headerLine;
            while ((headerLine = readLine(in)) != null && !headerLine.isEmpty()) {
                String lower = headerLine.toLowerCase(Locale.US);
                if (lower.startsWith("content-length:")) {
                    contentLength = parseIntSafe(headerLine.substring(15).trim(), 0);
                } else if (lower.startsWith("content-type:")) {
                    contentTypeHeader = headerLine.substring(13).trim();
                }
            }

            String path = fullTarget;
            String query = "";
            int qIdx = fullTarget.indexOf('?');
            if (qIdx >= 0) {
                path = fullTarget.substring(0, qIdx);
                query = fullTarget.substring(qIdx + 1);
            }

            if ("GET".equals(method)) {
                if ("/download".equals(path)) {
                    String fileParam = getQueryParam(query, "file");
                    serveFile(out, resolveSafeFile(fileParam));
                } else {
                    String subDirParam = getQueryParam(query, "path");
                    serveDirectoryHtml(out, resolveSafeFile(subDirParam));
                }
            } else if ("POST".equals(method) && "/upload".equals(path)) {
                String targetDirParam = getQueryParam(query, "path");
                File targetDir = resolveSafeFile(targetDirParam);
                if (targetDir == null || !targetDir.exists() || !targetDir.isDirectory()) {
                    targetDir = rootDir;
                }
                handleUpload(in, out, targetDir, contentTypeHeader, contentLength);
            } else if ("POST".equals(method) && "/delete".equals(path)) {
                handleDelete(out, query);
            } else {
                sendTextResponse(out, 405, "Method Not Allowed", "Método no soportado");
            }
            out.flush();
        } catch (IOException e) {
            if (running && listener != null) {
                listener.onServerError("Error en conexión: " + e.getMessage());
            }
        } catch (RuntimeException e) {
            if (running && listener != null) {
                listener.onServerError("Error interno al atender petición: " + e.getMessage());
            }
        } finally {
            closeQuietly(in);
            closeQuietly(out);
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void handleDelete(OutputStream out, String query) throws IOException{
        String fileParam = getQueryParam(query, "file");
        String dirParam = getQueryParam(query, "path");
        File target = resolveSafeFile(fileParam);
        File returnDir = resolveSafeFile(dirParam);
        if (returnDir == null || !returnDir.exists() || !returnDir.isDirectory()) {
            returnDir = rootDir;
        }

        if (target == null || !target.exists()) {
            sendTextResponse(out, 404, "Not Found", "Archivo no encontrado");
            return;
        }
        if (target.isDirectory()) {
            sendTextResponse(out, 400, "Bad Request", "Por seguridad no se borran carpetas desde aquí");
            return;
        }
        // Evita borrar la carpeta raíz o archivos fuera de rootDir
        String rootCanon = rootDir.getCanonicalPath();
        String targetCanon = target.getCanonicalPath();
        if (!targetCanon.startsWith(rootCanon + File.separator) || !target.delete()) {
            sendTextResponse(out, 500, "Internal Server Error", "No se pudo borrar el archivo");
            return;
        }

        String relDir = getRelativePath(returnDir);
        String redirect = "HTTP/1.1 303 See Other\r\n"
                + "Location: /?path=" + encodeUrl(relDir) + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(redirect.getBytes("US-ASCII"));
    }


    private File resolveSafeFile(String relPath) throws IOException {
        if (rootDir == null) {
            return null;
        }
        if (relPath == null || relPath.isEmpty()) {
            return rootDir;
        }
        String decoded = URLDecoder.decode(relPath, "UTF-8");
        File candidate = new File(rootDir, decoded);
        String rootCanonical = rootDir.getCanonicalPath();
        String candCanonical = candidate.getCanonicalPath();
        if (!candCanonical.startsWith(rootCanonical)) {
            return rootDir;
        }
        return candidate;
    }

    private void serveDirectoryHtml(OutputStream out, File dir) throws IOException {
        if (rootDir == null) {
            sendTextResponse(out, 500, "Internal Server Error", "Carpeta raíz no disponible");
            return;
        }
        if (dir == null || !dir.exists() || !dir.isDirectory()) {
            dir = rootDir;
        }
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset=\"UTF-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>WiFi File Server</title>")
                .append("<style>body{font-family:sans-serif;max-width:720px;margin:20px auto;padding:0 12px}")
                .append("li{margin:6px 0}form{margin:16px 0;padding:12px;border:1px solid #ccc}</style>")
                .append("</head><body><h2>Archivos en dispositivo</h2>");

        String relCurrent = getRelativePath(dir);
        html.append("<p>Ruta actual: /").append(escapeHtml(relCurrent)).append("</p>");

        File parent = dir.getParentFile();
        if (parent != null && !dir.getCanonicalPath().equals(rootDir.getCanonicalPath())) {
            String parentRel = getRelativePath(parent);
            html.append("<p><a href=\"/?path=").append(encodeUrl(parentRel))
                    .append("\">.. (Subir nivel)</a></p>");
        }

        html.append("<form method=\"POST\" action=\"/upload?path=").append(encodeUrl(relCurrent))
                .append("\" enctype=\"multipart/form-data\">")
                .append("<input type=\"file\" name=\"file\" required /> ")
                .append("<button type=\"submit\">Subir archivo</button></form><ul>");

        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f == null) {
                    continue;
                }
                String relItem = getRelativePath(f);
                if (f.isDirectory()) {
                    html.append("<li>[DIR] <a href=\"/?path=").append(encodeUrl(relItem)).append("\">")
                            .append(escapeHtml(f.getName())).append("/</a></li>");
                } else {
                    html.append("<li><a href=\"/download?file=").append(encodeUrl(relItem)).append("\">")
                            .append(escapeHtml(f.getName())).append("</a> (").append(f.length()).append(" B) ")
                            .append("<form method=\"POST\" action=\"/delete?file=").append(encodeUrl(relItem))
                            .append("&amp;path=").append(encodeUrl(relCurrent))
                            .append("\" style=\"display:inline;margin:0;padding:0;border:none\" ")
                            .append("onsubmit=\"return confirm('¿Borrar este archivo?');\">")
                            .append("<button type=\"submit\">Borrar</button></form></li>");
                }
            }
        }
        html.append("</ul></body></html>");

        byte[] body = html.toString().getBytes("UTF-8");
        String headers = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/html; charset=UTF-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes("US-ASCII"));
        out.write(body);
    }

    private void serveFile(OutputStream out, File file) throws IOException {
        if (file == null || !file.exists() || !file.isFile()) {
            sendTextResponse(out, 404, "Not Found", "Archivo no encontrado");
            return;
        }
        String mime = guessMimeType(file.getName());
        String headers = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + mime + "\r\n"
                + "Content-Length: " + file.length() + "\r\n"
                + "Content-Disposition: attachment; filename=\"" + sanitizeHeaderName(file.getName()) + "\"\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes("US-ASCII"));

        InputStream fileIn = null;
        try {
            fileIn = new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE);
            byte[] buf = new byte[BUFFER_SIZE];
            int read;
            while ((read = fileIn.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
        } finally {
            closeQuietly(fileIn);
        }
    }

    private void handleUpload(
            InputStream in,
            OutputStream out,
            File targetDir,
            String contentTypeHeader,
            int contentLength
    ) throws IOException {
        if (targetDir == null) {
            sendTextResponse(out, 500, "Internal Server Error", "Carpeta destino no disponible");
            return;
        }
        String boundary = extractBoundary(contentTypeHeader);
        if (boundary == null || contentLength <= 0) {
            sendTextResponse(out, 400, "Bad Request", "Solicitud de subida inválida");
            return;
        }

        byte[] rawBody = readExactBytes(in, contentLength);
        String filename = extractFilename(rawBody);
        if (filename == null || filename.trim().isEmpty()) {
            filename = "upload_" + System.currentTimeMillis() + ".bin";
        }
        filename = new File(filename).getName();

        byte[] boundaryBytes = ("--" + boundary).getBytes("ISO-8859-1");
        int headerEnd = indexOf(rawBody, "\r\n\r\n".getBytes("ISO-8859-1"), 0);
        int fileStart = (headerEnd >= 0) ? headerEnd + 4 : 0;
        int fileEnd = lastIndexOf(rawBody, boundaryBytes, rawBody.length);
        if (fileEnd >= 2 && rawBody[fileEnd - 2] == '\r' && rawBody[fileEnd - 1] == '\n') {
            fileEnd -= 2;
        }

        if (fileStart < 0 || fileEnd <= fileStart) {
            sendTextResponse(out, 400, "Bad Request", "No se detectó contenido de archivo");
            return;
        }

        File destFile = new File(targetDir, filename);
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(destFile);
            fos.write(rawBody, fileStart, fileEnd - fileStart);
            fos.flush();
        } finally {
            closeQuietly(fos);
        }

        String relDir = getRelativePath(targetDir);
        String redirect = "HTTP/1.1 303 See Other\r\n"
                + "Location: /?path=" + encodeUrl(relDir) + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(redirect.getBytes("US-ASCII"));
    }

    private String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream lineBuf = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                lineBuf.write(b);
            }
        }
        if (b == -1 && lineBuf.size() == 0) {
            return null;
        }
        return lineBuf.toString("ISO-8859-1");
    }

    private byte[] readExactBytes(InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int totalRead = 0;
        while (totalRead < length) {
            int r = in.read(data, totalRead, length - totalRead);
            if (r == -1) {
                break;
            }
            totalRead += r;
        }
        if (totalRead == length) {
            return data;
        }
        byte[] trimmed = new byte[totalRead];
        System.arraycopy(data, 0, trimmed, 0, totalRead);
        return trimmed;
    }

    private void sendTextResponse(OutputStream out, int code, String status, String msg) throws IOException {
        byte[] bytes = msg.getBytes("UTF-8");
        String resp = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(resp.getBytes("US-ASCII"));
        out.write(bytes);
    }

    private String getRelativePath(File target) throws IOException {
        if (rootDir == null || target == null) {
            return "";
        }
        String root = rootDir.getCanonicalPath();
        String cur = target.getCanonicalPath();
        if (cur.equals(root)) {
            return "";
        }
        if (!cur.startsWith(root)) {
            return "";
        }
        String sub = cur.substring(root.length());
        return sub.replace('\\', '/').replaceAll("^/+", "");
    }

    private String getQueryParam(String query, String key) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        String[] pairs = query.split("&");
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(key)) {
                return pair.substring(eq + 1);
            }
        }
        return "";
    }

    private String extractBoundary(String contentType) {
        if (contentType == null) {
            return null;
        }
        String marker = "boundary=";
        int idx = contentType.indexOf(marker);
        if (idx < 0) {
            return null;
        }
        String b = contentType.substring(idx + marker.length()).trim();
        if (b.startsWith("\"") && b.endsWith("\"") && b.length() > 1) {
            b = b.substring(1, b.length() - 1);
        }
        return b;
    }

    private String extractFilename(byte[] rawBody) throws IOException {
        int limit = Math.min(rawBody.length, 2048);
        String head = new String(rawBody, 0, limit, "UTF-8");
        String key = "filename=\"";
        int idx = head.indexOf(key);
        if (idx < 0) {
            return null;
        }
        int start = idx + key.length();
        int end = head.indexOf('"', start);
        if (end < 0) {
            return null;
        }
        return head.substring(start, end);
    }

    private String guessMimeType(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".txt") || lower.endsWith(".log")) return "text/plain; charset=UTF-8";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".zip")) return "application/zip";
        return "application/octet-stream";
    }

    private String sanitizeHeaderName(String name) {
        return name.replace("\"", "").replace("\r", "").replace("\n", "");
    }

    private String escapeHtml(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private String encodeUrl(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private int parseIntSafe(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return def;
        }
    }

    private int indexOf(byte[] haystack, byte[] needle, int from) {
        outer:
        for (int i = from; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private int lastIndexOf(byte[] haystack, byte[] needle, int upTo) {
        int start = Math.min(upTo - needle.length, haystack.length - needle.length);
        outer:
        for (int i = start; i >= 0; i--) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private void closeQuietly(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }
}

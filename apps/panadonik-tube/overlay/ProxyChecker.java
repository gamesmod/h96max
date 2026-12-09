package org.tvbox.panadonikproxy;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import org.tvbox.tubetransport.MediaSample;

/** TLS with default trust and HTTPS hostname verification. No cookies or credentials. */
final class ProxyChecker {
    private static final ScheduledThreadPoolExecutor DEADLINES = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "panadonik-probe-deadline");
        thread.setDaemon(true);
        return thread;
    });

    static {
        DEADLINES.setRemoveOnCancelPolicy(true);
    }

    static final class Result {
        final String status; final double mbps; final long ms;
        Result(String status,double mbps,long ms){this.status=status;this.mbps=mbps;this.ms=ms;}
        boolean usable(){return status.equals("WORKING")||status.equals("STABLE");}
    }
    static boolean validMedia(String value){
        return MediaSample.validUrl(value);
    }
    static Result check(Gateway.Upstream route, String media, int timeout, double min) {
        if (!validMedia(media)) return new Result("UNKNOWN", 0, 0);
        try {
            URL url = new URL(media);
            Result first = request(route, url, timeout, min);
            if (!first.usable()) return first;
            Result second = request(route, url, timeout, min);
            if (!second.usable()) return second;
            return new Result("STABLE", Math.min(first.mbps, second.mbps), Math.max(first.ms, second.ms));
        } catch (MalformedURLException e) {
            return new Result("UNKNOWN", 0, 0);
        }
    }
    static int mediaLength(int status, Map<String, String> headers) {
        String mime = headers.getOrDefault("content-type", "");
        String range = headers.getOrDefault("content-range", "");
        java.util.regex.Matcher bounds = java.util.regex.Pattern.compile("bytes 0-([0-9]+)/([0-9]+)").matcher(range);
        if (status != 206 || !mime.startsWith("video/")
                || !bounds.matches() || headers.containsKey("transfer-encoding")
                || !"identity".equalsIgnoreCase(headers.getOrDefault("content-encoding", "identity"))) return 0;
        try {
            int length = Integer.parseInt(headers.get("content-length"));
            long end = Long.parseLong(bounds.group(1));
            long total = Long.parseLong(bounds.group(2));
            return length >= 65536 && length <= 262144 && end == length - 1L && total > end ? length : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Result request(Gateway.Upstream p,URL u,int timeout,double min){
        long start=System.nanoTime();
        Socket raw = new Socket(Proxy.NO_PROXY);
        ScheduledFuture<?> deadlineTask = DEADLINES.schedule(() -> {
            try { raw.close(); } catch (IOException ignored) { }
        }, 2L * timeout, TimeUnit.MILLISECONDS);
        try (Socket connection = Gateway.connect(raw, p, u.getHost(), timeout)) {
            connection.setSoTimeout(timeout);
            SSLSocketFactory factory=(SSLSocketFactory)SSLSocketFactory.getDefault();
            try(SSLSocket tls=(SSLSocket)factory.createSocket(connection,u.getHost(),443,true)){
                SSLParameters params=tls.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");tls.setSSLParameters(params);
                tls.startHandshake();
                Gateway.write(tls.getOutputStream(), "GET " + u.getFile() + " HTTP/1.1\r\nHost: " + u.getHost()
                        + "\r\nConnection: close\r\nAccept-Encoding: identity\r\nRange: bytes=0-262143\r\n\r\n");
                InputStream in=tls.getInputStream();
                String statusLine=Gateway.line(in);
                if(!statusLine.matches("HTTP/1\\.[01] [0-9]{3}(?: .*)?"))return new Result("PROTOCOL_ERROR",0,0);
                int status=Integer.parseInt(statusLine.substring(9,12));
                Map<String,String> headers=new HashMap<>();
                boolean ended=false;
                for(int i=0;i<64;i++){
                    String line=Gateway.line(in);
                    if(line.isEmpty()){ended=true;break;}
                    int at=line.indexOf(':');
                    if (at <= 0) return new Result("PROTOCOL_ERROR", 0, 0);
                    String name = line.substring(0, at).toLowerCase(Locale.ROOT);
                    String old = headers.put(name, line.substring(at + 1).trim());
                    if (old != null && Arrays.asList("content-length", "content-type", "content-range",
                            "transfer-encoding", "content-encoding").contains(name)) {
                        return new Result("PROTOCOL_ERROR", 0, 0);
                    }
                }
                if(!ended)return new Result("PROTOCOL_ERROR",0,0);
                long latency=(System.nanoTime()-start)/1000000;
                int length = mediaLength(status, headers);
                if (length == 0) return new Result("CDN_BLOCKED", 0, latency);
                byte[] body = new byte[length];
                int total = 0;
                long bodyStart = System.nanoTime();
                long deadline = bodyStart + timeout * 1_000_000L;
                while (total < length) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0 || Thread.currentThread().isInterrupted()) break;
                    tls.setSoTimeout((int) Math.max(1, remaining / 1_000_000L));
                    int count = in.read(body, total, length - total);
                    if (count < 0) break;
                    total += count;
                }
                double mbps = MediaSample.megabitsPerSecond(total, start, System.nanoTime());
                return new Result(total != length || !MediaSample.hasMediaPayload(body)
                        ? "CDN_BLOCKED" : mbps < min ? "SLOW" : "WORKING", mbps, latency);
            }
        }catch(SSLException e){return new Result("TLS_ERROR",0,0);}
        catch(SocketTimeoutException|ConnectException e){return new Result("UNREACHABLE",0,0);}
        catch(IOException|RuntimeException e){return new Result("PROTOCOL_ERROR",0,0);}
        finally {
            deadlineTask.cancel(false);
        }
    }
}

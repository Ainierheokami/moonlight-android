package com.limelight.nvstream.http;

import android.os.Build;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.LinkedList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.ListIterator;
import java.util.List;
import java.util.Stack;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlPullParserFactory;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.limelight.BuildConfig;
import com.limelight.LimeLog;
import com.limelight.nvstream.ConnectionContext;
import com.limelight.nvstream.StreamEnhancement;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.jni.MoonBridge;

import okhttp3.ConnectionPool;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;


public class NvHTTP {
    private String uniqueId;
    private PairingManager pm;

    private static final int DEFAULT_HTTPS_PORT = 47984;
    public static final int DEFAULT_HTTP_PORT = 47989;
    public static final int SHORT_CONNECTION_TIMEOUT = 3000;
    public static final int LONG_CONNECTION_TIMEOUT = 5000;
    public static final int READ_TIMEOUT = 7000;

    // Print URL and content to logcat on debug builds
    private static boolean verbose = BuildConfig.DEBUG;

    private HttpUrl baseUrlHttp;

    private int httpsPort;
    
    private OkHttpClient httpClientLongConnectTimeout;
    private OkHttpClient httpClientLongConnectNoReadTimeout;
    private OkHttpClient httpClientShortConnectTimeout;

    private X509TrustManager defaultTrustManager;
    private X509TrustManager trustManager;
    private X509KeyManager keyManager;
    private X509Certificate serverCert;

    void setServerCert(X509Certificate serverCert) {
        this.serverCert = serverCert;
    }

    private static X509TrustManager getDefaultTrustManager() {
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((KeyStore) null);

            for (TrustManager tm : tmf.getTrustManagers()) {
                if (tm instanceof X509TrustManager) {
                    return (X509TrustManager) tm;
                }
            }
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        } catch (KeyStoreException e) {
            throw new RuntimeException(e);
        }

        throw new IllegalStateException("No X509 trust manager found");
    }

    private void initializeHttpState(final LimelightCryptoProvider cryptoProvider) {
        keyManager = new X509KeyManager() {
            public String chooseClientAlias(String[] keyTypes,
                    Principal[] issuers, Socket socket) { return "Limelight-RSA"; }
            public String chooseServerAlias(String keyType, Principal[] issuers,
                    Socket socket) { return null; }
            public X509Certificate[] getCertificateChain(String alias) {
                return new X509Certificate[] {cryptoProvider.getClientCertificate()};
            }
            public String[] getClientAliases(String keyType, Principal[] issuers) { return null; }
            public PrivateKey getPrivateKey(String alias) {
                return cryptoProvider.getClientPrivateKey();
            }
            public String[] getServerAliases(String keyType, Principal[] issuers) { return null; }
        };

        defaultTrustManager = getDefaultTrustManager();
        trustManager = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
            public void checkClientTrusted(X509Certificate[] certs, String authType) {
                throw new IllegalStateException("Should never be called");
            }
            public void checkServerTrusted(X509Certificate[] certs, String authType) throws CertificateException {
                try {
                    // Try the default trust manager first to allow pairing with certificates
                    // that chain up to a trusted root CA. This will raise CertificateException
                    // if the certificate is not trusted (expected for GFE's self-signed certs).
                    defaultTrustManager.checkServerTrusted(certs, authType);
                } catch (CertificateException e) {
                    // Check the server certificate if we've paired to this host
                    if (certs.length == 1 && NvHTTP.this.serverCert != null) {
                        if (!certs[0].equals(NvHTTP.this.serverCert)) {
                            throw new CertificateException("Certificate mismatch");
                        }
                    }
                    else {
                        // The cert chain doesn't look like a self-signed cert or we don't have
                        // a certificate pinned, so re-throw the original validation error.
                        throw e;
                    }
                }
            }
        };

        HostnameVerifier hv = new HostnameVerifier() {
            public boolean verify(String hostname, SSLSession session) {
                try {
                    Certificate[] certificates = session.getPeerCertificates();
                    if (certificates.length == 1 && certificates[0].equals(NvHTTP.this.serverCert)) {
                        // Allow any hostname if it's our pinned cert
                        return true;
                    }
                } catch (SSLPeerUnverifiedException e) {
                    LimeLog.warning(e);
                }

                // Fall back to default HostnameVerifier for validating CA-issued certs
                return HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session);
            }
        };

        httpClientLongConnectTimeout = new OkHttpClient.Builder()
                .connectionPool(new ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
                .hostnameVerifier(hv)
                .readTimeout(READ_TIMEOUT, TimeUnit.MILLISECONDS)
                .connectTimeout(LONG_CONNECTION_TIMEOUT, TimeUnit.MILLISECONDS)
                .proxy(Proxy.NO_PROXY)
                .build();

        httpClientShortConnectTimeout = httpClientLongConnectTimeout.newBuilder()
                .connectTimeout(SHORT_CONNECTION_TIMEOUT, TimeUnit.MILLISECONDS)
                .build();

        httpClientLongConnectNoReadTimeout = httpClientLongConnectTimeout.newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build();
    }

    public HttpUrl getHttpsUrl(boolean likelyOnline) throws IOException {
        if (httpsPort == 0) {
            // Fetch the HTTPS port if we don't have it already
            httpsPort = getHttpsPort(openHttpConnectionToString(likelyOnline ? httpClientLongConnectTimeout : httpClientShortConnectTimeout,
                    baseUrlHttp, "serverinfo"));
        }

        return new HttpUrl.Builder().scheme("https").host(baseUrlHttp.host()).port(httpsPort).build();
    }
    
    public NvHTTP(ComputerDetails.AddressTuple address, int httpsPort, String uniqueId, X509Certificate serverCert, LimelightCryptoProvider cryptoProvider) throws IOException {
        // Use the same UID for all Moonlight clients so we can quit games
        // started by other Moonlight clients.
        this.uniqueId = "0123456789ABCDEF";

        this.serverCert = serverCert;

        initializeHttpState(cryptoProvider);

        this.httpsPort = httpsPort;

        try {
            // If this is an IPv4-mapped IPv6 address, OkHTTP will choke on it if it's
            // in IPv6 form, because InetAddress.getByName() will return an Inet4Address
            // for what OkHTTP thinks is an IPv6 address. Normalize it into IPv4 form
            // to avoid triggering this bug.
            String addressString = address.address;
            if (addressString.contains(":") && addressString.contains(".")) {
                InetAddress addr = InetAddress.getByName(addressString);
                if (addr instanceof Inet4Address) {
                    addressString = ((Inet4Address)addr).getHostAddress();
                }
            }

            this.baseUrlHttp = new HttpUrl.Builder()
                    .scheme("http")
                    .host(addressString)
                    .port(address.port)
                    .build();
        } catch (IllegalArgumentException e) {
            // Encapsulate IllegalArgumentException into IOException for callers to handle more easily
            throw new IOException(e);
        }

        this.pm = new PairingManager(this, cryptoProvider);
    }

    static String getXmlString(Reader r, String tagname, boolean throwIfMissing) throws XmlPullParserException, IOException {
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser xpp = factory.newPullParser();

        xpp.setInput(r);
        int eventType = xpp.getEventType();
        Stack<String> currentTag = new Stack<String>();
        
        while (eventType != XmlPullParser.END_DOCUMENT) {
            switch (eventType) {
            case (XmlPullParser.START_TAG):
                if (xpp.getName().equals("root")) {
                    verifyResponseStatus(xpp);
                }
                currentTag.push(xpp.getName());
                break;
            case (XmlPullParser.END_TAG):
                currentTag.pop();
                break;
            case (XmlPullParser.TEXT):
                if (currentTag.peek().equals(tagname)) {
                    return xpp.getText();
                }
                break;
            }
            eventType = xpp.next();
        }

        if (throwIfMissing) {
            // We throw an XmlPullParserException here for ease of handling in all the various callers.
            // We could also throw an IOException, but some callers expect those in cases where the
            // host may not be reachable. We want to distinguish unreachable hosts vs. hosts that
            // are returning garbage XML to us, so we use XmlPullParserException instead.
            throw new XmlPullParserException("Missing mandatory field in host response: "+tagname);
        }

        return null;
    }

    static String getXmlString(String str, String tagname, boolean throwIfMissing) throws XmlPullParserException, IOException {
        return getXmlString(new StringReader(str), tagname, throwIfMissing);
    }
    
    private static void verifyResponseStatus(XmlPullParser xpp) throws HostHttpResponseException {
        // We use Long.parseLong() because in rare cases GFE can send back a status code of
        // 0xFFFFFFFF, which will cause Integer.parseInt() to throw a NumberFormatException due
        // to exceeding Integer.MAX_VALUE. We'll get the desired error code of -1 by just casting
        // the resulting long into an int.
        int statusCode = (int)Long.parseLong(xpp.getAttributeValue(XmlPullParser.NO_NAMESPACE, "status_code"));
        if (statusCode != 200) {
            String statusMsg = xpp.getAttributeValue(XmlPullParser.NO_NAMESPACE, "status_message");
            if (statusCode == -1 && "Invalid".equals(statusMsg)) {
                // Special case handling an audio capture error which GFE doesn't
                // provide any useful status message for.
                statusCode = 418;
                statusMsg = "Missing audio capture device. Reinstall GeForce Experience.";
            }
            throw new HostHttpResponseException(statusCode, statusMsg);
        }
    }
    
    public String getServerInfo(boolean likelyOnline) throws IOException, XmlPullParserException {
        String resp;

        // If we believe the PC is online, give it a little extra time to respond
        OkHttpClient client = likelyOnline ? httpClientLongConnectTimeout : httpClientShortConnectTimeout;
        
        //
        // TODO: Shield Hub uses HTTP for this and is able to get an accurate PairStatus with HTTP.
        // For some reason, we always see PairStatus is 0 over HTTP and only 1 over HTTPS. It looks
        // like there are extra request headers required to make this stuff work over HTTP.
        //

        // When we have a pinned cert, use HTTPS to fetch serverinfo and fall back on cert mismatch
        if (serverCert != null) {
            try {
                try {
                    resp = openHttpConnectionToString(client, getHttpsUrl(likelyOnline), "serverinfo");
                } catch (SSLHandshakeException e) {
                    // Detect if we failed due to a server cert mismatch
                    if (e.getCause() instanceof CertificateException) {
                        // Jump to the GfeHttpResponseException exception handler to retry
                        // over HTTP which will allow us to pair again to update the cert
                        throw new HostHttpResponseException(401, "Server certificate mismatch");
                    }
                    else {
                        throw e;
                    }
                }

                // This will throw an exception if the request came back with a failure status.
                // We want this because it will throw us into the HTTP case if the client is unpaired.
                getServerVersion(resp);
            }
            catch (HostHttpResponseException e) {
                if (e.getErrorCode() == 401) {
                    // Cert validation error - fall back to HTTP
                    return openHttpConnectionToString(client, baseUrlHttp, "serverinfo");
                }

                // If it's not a cert validation error, throw it
                throw e;
            }

            return resp;
        }
        else {
            // No pinned cert, so use HTTP
            return openHttpConnectionToString(client, baseUrlHttp, "serverinfo");
        }
    }

    private static ComputerDetails.AddressTuple makeTuple(String address, int port) {
        if (address == null) {
            return null;
        }

        return new ComputerDetails.AddressTuple(address, port);
    }

    public ComputerDetails getComputerDetails(String serverInfo) throws IOException, XmlPullParserException {
        ComputerDetails details = new ComputerDetails();

        details.name = getXmlString(serverInfo, "hostname", false);
        if (details.name == null || details.name.isEmpty()) {
            details.name = "UNKNOWN";
        }

        // UUID is mandatory to determine which machine is responding
        details.uuid = getXmlString(serverInfo, "uniqueid", true);

        details.httpsPort = getHttpsPort(serverInfo);

        details.macAddress = getXmlString(serverInfo, "mac", false);

        // FIXME: Do we want to use the current port?
        details.localAddress = makeTuple(getXmlString(serverInfo, "LocalIP", false), baseUrlHttp.port());

        // This is missing on on recent GFE versions, but it's present on Sunshine
        details.externalPort = getExternalPort(serverInfo);
        details.remoteAddress = makeTuple(getXmlString(serverInfo, "ExternalIP", false), details.externalPort);

        details.pairState = getPairState(serverInfo);
        details.runningGameId = getCurrentGame(serverInfo);

        // The MJOLNIR codename was used by GFE but never by any third-party server
        details.nvidiaServer = getXmlString(serverInfo, "state", true).contains("MJOLNIR");

        // We could reach it so it's online
        details.state = ComputerDetails.State.ONLINE;

        return details;
    }
    
    public ComputerDetails getComputerDetails(boolean likelyOnline) throws IOException, XmlPullParserException {
        return getComputerDetails(getServerInfo(likelyOnline));
    }

    // This hack is Android-specific but we do it on all platforms
    // because it doesn't really matter
    private OkHttpClient performAndroidTlsHack(OkHttpClient client) {
        // Doing this each time we create a socket is required
        // to avoid the SSLv3 fallback that causes connection failures
        try {
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(new KeyManager[] { keyManager }, new TrustManager[] { trustManager }, new SecureRandom());
            return client.newBuilder().sslSocketFactory(sc.getSocketFactory(), trustManager).build();
        } catch (NoSuchAlgorithmException | KeyManagementException e) {
            throw new RuntimeException(e);
        }
    }

    private HttpUrl getCompleteUrl(HttpUrl baseUrl, String path, String query) {
        return baseUrl.newBuilder()
                .addPathSegment(path)
                .query(query)
                .addQueryParameter("uniqueid", uniqueId)
                .addQueryParameter("uuid", UUID.randomUUID().toString())
                .build();
    }

    private ResponseBody openHttpConnection(OkHttpClient client, HttpUrl baseUrl, String path) throws IOException {
        return openHttpConnection(client, baseUrl, path, null);
    }

    // Read timeout should be enabled for any HTTP query that requires no outside action
    // on the GFE server. Examples of queries that DO require outside action are launch, resume, and quit.
    // The initial pair query does require outside action (user entering a PIN) but subsequent pairing
    // queries do not.
    private ResponseBody openHttpConnection(OkHttpClient client, HttpUrl baseUrl, String path, String query) throws IOException {
        if (requestsCancelled) {
            throw new IOException("Canceled");
        }
        HttpUrl completeUrl = getCompleteUrl(baseUrl, path, query);
        Request request = new Request.Builder().url(completeUrl).get().build();
        Response response = performAndroidTlsHack(client).newCall(request).execute();

        ResponseBody body = response.body();
        
        if (response.isSuccessful()) {
            return body;
        }
        
        // Unsuccessful, so close the response body
        if (body != null) {
            body.close();
        }
        
        if (response.code() == 404) {
            throw new FileNotFoundException(completeUrl.toString());
        }
        else {
            throw new HostHttpResponseException(response.code(), response.message());
        }
    }

    /**
     * Upload an oversized clipboard payload to Foundation Sunshine's
     * certificate-authenticated blob endpoint.
     */
    public ClipboardBlobUploadResult uploadClipboardBlob(String mime, byte[] data) throws IOException {
        if (mime == null || mime.isEmpty() || data == null || data.length == 0) {
            throw new IOException("Invalid clipboard blob upload");
        }

        HttpUrl url = getHttpsUrl(true).newBuilder()
                .addPathSegments("api/v1/clipboard/blob")
                .build();
        RequestBody requestBody = RequestBody.create(data, MediaType.parse("application/octet-stream"));
        Request request = new Request.Builder()
                .url(url)
                .post(requestBody)
                .addHeader("X-Clipboard-Mime", mime)
                .build();

        try (Response response = performAndroidTlsHack(clipboardBlobClient()).newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful()) {
                if (body != null) {
                    body.close();
                }
                throw new HostHttpResponseException(response.code(), response.message());
            }
            if (body == null) {
                throw new IOException("Empty clipboard blob upload response");
            }

            JSONObject json;
            try {
                json = new JSONObject(body.string());
            } catch (JSONException e) {
                throw new IOException("Clipboard blob upload response is not JSON", e);
            }

            String id = json.optString("id").trim();
            if (id.isEmpty()) {
                throw new IOException("Clipboard blob upload response missing id");
            }
            String responseMime = json.optString("mime", mime);
            long size = json.optLong("size", data.length);
            if (size < 0) {
                size = data.length;
            }
            return new ClipboardBlobUploadResult(id,
                    responseMime.isEmpty() ? mime : responseMime, size);
        }
    }

    /** Download a previously advertised Foundation Sunshine clipboard blob. */
    public byte[] downloadClipboardBlob(String id) throws IOException {
        if (id == null || id.isEmpty()) {
            throw new IOException("Invalid clipboard blob id");
        }

        HttpUrl url = getHttpsUrl(true).newBuilder()
                .addPathSegments("api/v1/clipboard/blob")
                .addPathSegment(id)
                .build();
        Request request = new Request.Builder().url(url).get().build();

        try (Response response = performAndroidTlsHack(clipboardBlobClient()).newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful()) {
                if (body != null) {
                    body.close();
                }
                throw new HostHttpResponseException(response.code(), response.message());
            }
            if (body == null) {
                throw new IOException("Empty clipboard blob response");
            }
            return body.bytes();
        }
    }

    /**
     * Opens a file of a host file offer for reading ({@code route} is the offer's path, e.g.
     * {@code api/v1/file-transfer/<id>/<index>}), from {@code offset} on. The caller closes the response.
     * A resumed read (offset &gt; 0) must come back as 206 starting at {@code offset}: a host that ignored the
     * range would otherwise have the file written twice.
     */
    public Response openFileTransferDownload(String route, long offset) throws IOException {
        HttpUrl url = getHttpsUrl(true).newBuilder().addPathSegments(route).build();
        Request.Builder builder = new Request.Builder().url(url).get();
        if (offset > 0) {
            builder.addHeader("Range", "bytes=" + offset + "-");
        }
        OkHttpClient client = httpClientLongConnectTimeout.newBuilder()
                .readTimeout(60, TimeUnit.SECONDS) // no data for this long: the transfer stalled
                .build();
        Response response = performAndroidTlsHack(client).newCall(builder.build()).execute();
        int code = response.code();
        if (offset > 0 ? code != 206 : code != 200) {
            response.close();
            throw new HostHttpResponseException(code, offset > 0 && code == 200
                    ? "Host ignored the range request" : response.message());
        }
        if (offset > 0) {
            String range = response.header("Content-Range", "");
            if (range == null || !range.trim().startsWith("bytes " + offset + "-")) {
                response.close();
                throw new IOException("Unexpected Content-Range: " + range);
            }
        }
        return response;
    }

    /**
     * Answers a host chunk request (clipboard kind 5) of files offered from here: the bytes, or an empty
     * body with {@code X-File-Transfer-Error} when {@code error} is set. Gives up when the upload stops
     * making progress (OkHttp's write timeout applies per write), not after a fixed total time.
     */
    public void postFileTransferChunk(String ticket, byte[] data, int length, String error) throws IOException {
        HttpUrl url = getHttpsUrl(true).newBuilder()
                .addPathSegments("api/v1/file-transfer/chunk")
                .addPathSegment(ticket)
                .build();
        byte[] body = error != null || data == null ? new byte[0] : data;
        int bodyLength = error != null || data == null ? 0 : length;
        Request.Builder builder = new Request.Builder().url(url)
                .post(RequestBody.create(body, MediaType.parse("application/octet-stream"), 0, bodyLength));
        if (error != null) {
            builder.addHeader("X-File-Transfer-Error", error);
        }
        OkHttpClient client = httpClientLongConnectTimeout.newBuilder()
                .writeTimeout(30, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
        try (Response response = performAndroidTlsHack(client).newCall(builder.build()).execute()) {
            if (!response.isSuccessful()) {
                throw new HostHttpResponseException(response.code(), response.message());
            }
        }
    }

    private OkHttpClient clipboardBlobClient() {
        return httpClientLongConnectTimeout.newBuilder()
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    private String openHttpPostJson(OkHttpClient client, HttpUrl baseUrl, String path, String jsonBody) throws IOException {
        HttpUrl completeUrl = getCompleteUrl(baseUrl, path, null);
        RequestBody requestBody = RequestBody.create(jsonBody, MediaType.parse("application/json; charset=utf-8"));
        Request request = new Request.Builder().url(completeUrl).post(requestBody).build();
        Response response = performAndroidTlsHack(client).newCall(request).execute();
        ResponseBody body = response.body();
        if (response.isSuccessful() && body != null) {
            String responseString = body.string();
            body.close();
            if (verbose) {
                LimeLog.info(completeUrl + " <- " + responseString);
            }
            return responseString;
        }
        if (body != null) {
            body.close();
        }
        throw new HostHttpResponseException(response.code(), response.message());
    }

    /** POSTs JSON and returns the body even for error statuses when the host replied with JSON. */
    private String openHttpPostJsonAllowError(OkHttpClient client, HttpUrl baseUrl, String path, String jsonBody) throws IOException {
        HttpUrl completeUrl = getCompleteUrl(baseUrl, path, null);
        RequestBody requestBody = RequestBody.create(jsonBody, MediaType.parse("application/json; charset=utf-8"));
        Request request = new Request.Builder().url(completeUrl).post(requestBody).build();
        try (Response response = performAndroidTlsHack(client).newCall(request).execute()) {
            ResponseBody body = response.body();
            String responseString = body != null ? body.string() : "";
            if (verbose) {
                LimeLog.info(completeUrl + " <- " + responseString);
            }
            if (response.isSuccessful() || looksLikeJsonObject(responseString)) {
                return responseString;
            }
            throw new HostHttpResponseException(response.code(), response.message());
        }
    }

    private String openHttpConnectionToString(OkHttpClient client, HttpUrl baseUrl, String path) throws IOException {
        return openHttpConnectionToString(client, baseUrl, path, null);
    }

    private String openHttpConnectionToString(OkHttpClient client, HttpUrl baseUrl, String path, String query) throws IOException {
        try {
            ResponseBody resp = openHttpConnection(client, baseUrl, path, query);
            String respString = resp.string();
            resp.close();

            if (verbose && !path.equals("serverinfo")) {
                LimeLog.info(getCompleteUrl(baseUrl, path, query)+" -> "+respString);
            }

            return respString;
        } catch (IOException e) {
            if (verbose && !path.equals("serverinfo")) {
                LimeLog.warning(getCompleteUrl(baseUrl, path, query)+" -> "+e.getMessage());
                LimeLog.warning(e);
            }
            
            throw e;
        }
    }

    public String getServerVersion(String serverInfo) throws XmlPullParserException, IOException {
        // appversion is present in all supported GFE versions
        return getXmlString(serverInfo, "appversion", true);
    }

    public PairingManager.PairState getPairState() throws IOException, XmlPullParserException {
        return getPairState(getServerInfo(true));
    }

    public PairingManager.PairState getPairState(String serverInfo) throws IOException, XmlPullParserException {
        // appversion is present in all supported GFE versions
        return NvHTTP.getXmlString(serverInfo, "PairStatus", true).equals("1") ?
                PairState.PAIRED : PairState.NOT_PAIRED;
    }
    
    public long getMaxLumaPixelsH264(String serverInfo) throws XmlPullParserException, IOException {
        // MaxLumaPixelsH264 wasn't present on old GFE versions
        String str = getXmlString(serverInfo, "MaxLumaPixelsH264", false);
        if (str != null) {
            return Long.parseLong(str);
        } else {
            return 0;
        }
    }
    
    public long getMaxLumaPixelsHEVC(String serverInfo) throws XmlPullParserException, IOException {
        // MaxLumaPixelsHEVC wasn't present on old GFE versions
        String str = getXmlString(serverInfo, "MaxLumaPixelsHEVC", false);
        if (str != null) {
            return Long.parseLong(str);
        } else {
            return 0;
        }
    }

    // Possible meaning of bits
    // Bit 0: H.264 Baseline
    // Bit 1: H.264 High
    // ----
    // Bit 8: HEVC Main
    // Bit 9: HEVC Main10
    // Bit 10: HEVC Main10 4:4:4
    // Bit 11: ???
    public long getServerCodecModeSupport(String serverInfo) throws XmlPullParserException, IOException {
        // ServerCodecModeSupport wasn't present on old GFE versions
        String str = getXmlString(serverInfo, "ServerCodecModeSupport", false);
        if (str != null) {
            return Long.parseLong(str);
        } else {
            return 0;
        }
    }
    
    /** Foundation Sunshine on Windows since 2026-12: accepts physicalScreenMode. */
    public boolean supportsPhysicalScreenModes(String serverInfo) throws XmlPullParserException, IOException {
        return "1".equals(getXmlString(serverInfo, "FoundationPhysicalScreenModes", false));
    }

    public String getGpuType(String serverInfo) throws XmlPullParserException, IOException {
        // ServerCodecModeSupport wasn't present on old GFE versions
        return getXmlString(serverInfo, "gputype", false);
    }

    public String getGfeVersion(String serverInfo) throws XmlPullParserException, IOException {
        // ServerCodecModeSupport wasn't present on old GFE versions
        return getXmlString(serverInfo, "GfeVersion", false);
    }

    public List<String> getDisplayNames(String serverInfo) {
        HashSet<String> names = new HashSet<String>();
        String[] tagNames = new String[] {
                "display_name", "displayName", "DisplayName", "name", "Name"
        };

        for (String tagName : tagNames) {
            int index = 0;
            String startTag = "<" + tagName + ">";
            String endTag = "</" + tagName + ">";
            while ((index = serverInfo.indexOf(startTag, index)) >= 0) {
                int valueStart = index + startTag.length();
                int valueEnd = serverInfo.indexOf(endTag, valueStart);
                if (valueEnd < 0) {
                    break;
                }
                String value = serverInfo.substring(valueStart, valueEnd).trim();
                if (!value.isEmpty() && !value.contains("_SERVER_")) {
                    names.add(value);
                }
                index = valueEnd + endTag.length();
            }
        }

        ArrayList<String> sortedNames = new ArrayList<String>(names);
        Collections.sort(sortedNames);
        return sortedNames;
    }

    public static class DisplayInfo {
        public final String displayName;
        public final String friendlyName;
        public final String deviceId;
        public final Integer currentScalePercent;
        public final Integer recommendedScalePercent;
        public final List<Integer> supportedScalePercents;
        public final boolean scaleSetSupported;
        /** Host-provided reason when scale options could not be loaded, or null. */
        public final String scaleStatusMessage;
        /**
         * The host resolved this as the display the stream is capturing ({@code target=current}). Queries and
         * changes for it go by that target, so a display name or id that now points at another monitor (GDI
         * names are reassigned when displays come and go) cannot redirect them.
         */
        public final boolean currentCapture;

        public DisplayInfo(String displayName, String friendlyName, String deviceId) {
            this(displayName, friendlyName, deviceId, null, null, new ArrayList<Integer>(), false);
        }

        public DisplayInfo(String displayName, String friendlyName, String deviceId,
                           Integer currentScalePercent, Integer recommendedScalePercent,
                           List<Integer> supportedScalePercents, boolean scaleSetSupported) {
            this(displayName, friendlyName, deviceId, currentScalePercent, recommendedScalePercent,
                    supportedScalePercents, scaleSetSupported, null);
        }

        public DisplayInfo(String displayName, String friendlyName, String deviceId,
                           Integer currentScalePercent, Integer recommendedScalePercent,
                           List<Integer> supportedScalePercents, boolean scaleSetSupported,
                           String scaleStatusMessage) {
            this(displayName, friendlyName, deviceId, currentScalePercent, recommendedScalePercent,
                    supportedScalePercents, scaleSetSupported, scaleStatusMessage, false);
        }

        public DisplayInfo(String displayName, String friendlyName, String deviceId,
                           Integer currentScalePercent, Integer recommendedScalePercent,
                           List<Integer> supportedScalePercents, boolean scaleSetSupported,
                           String scaleStatusMessage, boolean currentCapture) {
            this.currentCapture = currentCapture;
            this.displayName = displayName;
            this.friendlyName = friendlyName;
            this.deviceId = deviceId;
            this.currentScalePercent = currentScalePercent;
            this.recommendedScalePercent = recommendedScalePercent;
            this.supportedScalePercents = supportedScalePercents != null
                    ? Collections.unmodifiableList(new ArrayList<Integer>(supportedScalePercents))
                    : Collections.<Integer>emptyList();
            this.scaleSetSupported = scaleSetSupported;
            this.scaleStatusMessage = scaleStatusMessage;
        }

        DisplayInfo withScaleStatusMessage(String message) {
            return new DisplayInfo(displayName, friendlyName, deviceId, currentScalePercent,
                    recommendedScalePercent, supportedScalePercents, scaleSetSupported, message, currentCapture);
        }

        /** The same display addressed by its name and id (for use after the stream, when there is no target). */
        public DisplayInfo asSpecificDisplay() {
            return currentCapture ? new DisplayInfo(displayName, friendlyName, deviceId, currentScalePercent,
                    recommendedScalePercent, supportedScalePercents, scaleSetSupported, scaleStatusMessage, false)
                    : this;
        }

        public boolean supportsScale() {
            return scaleSetSupported && !supportedScalePercents.isEmpty();
        }

        @Override
        public String toString() {
            if (friendlyName != null && !friendlyName.isEmpty() && !friendlyName.equals(displayName)) {
                return displayName + " (" + friendlyName + ")";
            }
            return displayName;
        }
    }

    public List<DisplayInfo> getDisplays() throws IOException, XmlPullParserException {
        return getDisplays(true);
    }

    /**
     * {@code withScale}: also ask for the scale (DPI) options of each display that came without
     * them, one request per display. Not worth the wait when only the displays matter.
     */
    public List<DisplayInfo> getDisplays(boolean withScale) throws IOException, XmlPullParserException {
        try {
            String jsonStr = openHttpConnectionToString(httpClientLongConnectTimeout, getHttpsUrl(true), "displays");
            JSONObject json = new JSONObject(jsonStr);
            if (json.optInt("status_code", 200) != 200) {
                throw new IOException("Failed to get displays: " + json.optString("status_message"));
            }

            JSONArray displaysArray = json.optJSONArray("displays");
            if (displaysArray == null || displaysArray.length() == 0) {
                // Nothing enumerated; still ask the host for the primary display's scale options.
                ArrayList<DisplayInfo> list = new ArrayList<DisplayInfo>();
                DisplayInfo primary = withScale ? loadPrimaryDisplayScaleOptions() : null;
                if (primary != null) {
                    list.add(primary);
                }
                return list;
            }

            ArrayList<DisplayInfo> list = new ArrayList<DisplayInfo>();
            for (int i = 0; i < displaysArray.length(); i++) {
                JSONObject display = displaysArray.getJSONObject(i);
                String displayName = display.optString("display_name", "");
                String rawDisplayName = displayName;
                String friendlyName = display.optString("friendly_name", "");
                String deviceId = display.optString("device_id", "");
                if (displayName.isEmpty()) {
                    displayName = "Display " + (i + 1);
                }

                Integer currentScalePercent = display.has("current_scale_percent") && !display.isNull("current_scale_percent")
                        ? display.optInt("current_scale_percent") : null;
                Integer recommendedScalePercent = display.has("recommended_scale_percent") && !display.isNull("recommended_scale_percent")
                        ? display.optInt("recommended_scale_percent") : null;
                ArrayList<Integer> supportedScalePercents = new ArrayList<Integer>();
                JSONArray scaleValues = display.optJSONArray("supported_scale_percents");
                if (scaleValues != null) {
                    for (int scaleIndex = 0; scaleIndex < scaleValues.length(); scaleIndex++) {
                        if (!scaleValues.isNull(scaleIndex)) {
                            supportedScalePercents.add(scaleValues.optInt(scaleIndex));
                        }
                    }
                }
                boolean scaleFieldsPresent = display.has("scale_set_supported")
                        || display.has("supported_scale_percents");
                boolean scaleSetSupported = display.optBoolean("scale_set_supported", false);
                DisplayInfo displayInfo = new DisplayInfo(displayName, friendlyName, deviceId, currentScalePercent,
                        recommendedScalePercent, supportedScalePercents, scaleSetSupported);
                if (withScale && (!scaleFieldsPresent || !displayInfo.supportsScale())) {
                    // /displays may include the scale fields with an empty/unsupported
                    // result when display enumeration cannot match the Windows display
                    // metadata (this is common with virtual displays). Query the dedicated
                    // endpoint before concluding that the display cannot be scaled.
                    // Don't send the synthetic "Display N" placeholder as a display name.
                    displayInfo = loadDisplayScaleOptions(displayInfo, rawDisplayName);
                }
                list.add(displayInfo);
            }
            return list;
        } catch (JSONException e) {
            throw new IOException("Failed to parse displays response: " + e.getMessage(), e);
        } catch (FileNotFoundException e) {
            List<String> names = getDisplayNames(getServerInfo(true));
            ArrayList<DisplayInfo> list = new ArrayList<DisplayInfo>();
            for (String name : names) {
                DisplayInfo named = new DisplayInfo(name, "", "");
                list.add(withScale ? loadDisplayScaleOptions(named, name) : named);
            }
            if (list.isEmpty() && withScale) {
                DisplayInfo primary = loadPrimaryDisplayScaleOptions();
                if (primary != null) {
                    list.add(primary);
                }
            }
            return list;
        }
    }

    /**
     * Queries /display-scale-options without a display selector, which the host resolves to
     * the primary active display. Returns null if the host doesn't support scaling.
     */
    private DisplayInfo loadPrimaryDisplayScaleOptions() {
        DisplayInfo info = loadDisplayScaleOptions(new DisplayInfo("", "", ""), null);
        return info.supportsScale() ? info : null;
    }

    private DisplayInfo loadDisplayScaleOptions(DisplayInfo displayInfo, String queryDisplayName) {
        try {
            return queryDisplayScaleOptions(displayInfo, queryDisplayName);
        } catch (Exception e) {
            // The endpoint is optional for older Sunshine/GFE implementations.
            return displayInfo.withScaleStatusMessage(e.getMessage());
        }
    }

    /**
     * Fetches fresh scale options for one display, retrying a few times.
     *
     * <p>The DPI query on the host can fail transiently, especially for virtual displays that were
     * just created or are being reconfigured at stream start (QueryDisplayConfig /
     * DisplayConfigGetDeviceInfo race with the topology change). A single failed probe used to be
     * cached as "unsupported", which made DPI adjustment work only some of the time.</p>
     *
     * <p>Never throws; on failure the returned info has {@link DisplayInfo#supportsScale()} false
     * and carries the host's reason in {@link DisplayInfo#scaleStatusMessage}.</p>
     */
    public DisplayInfo refreshDisplayScaleOptions(DisplayInfo displayInfo, int attempts) {
        if (displayInfo == null) {
            displayInfo = new DisplayInfo("", "", "");
        }
        if (displayInfo.currentCapture) {
            return refreshCurrentCapture(displayInfo, attempts);
        }
        String queryName = isSyntheticDisplayName(displayInfo.displayName) ? null : displayInfo.displayName;
        String lastError = null;
        for (int attempt = 0; attempt < Math.max(1, attempts); attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(350L * attempt);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            try {
                DisplayInfo info = queryDisplayScaleOptions(displayInfo, queryName);
                if (info.supportsScale()) {
                    return info;
                }
                // The host falls back from a stale device_id to display_name on its own.
                lastError = info.scaleStatusMessage;
            } catch (HostHttpResponseException e) {
                lastError = e.getMessage();
                if (e.getErrorCode() == 501) {
                    break; // Host platform has no DPI support; retrying won't help.
                }
            } catch (Exception e) {
                lastError = e.getMessage();
            }
        }
        return displayInfo.withScaleStatusMessage(lastError);
    }

    private DisplayInfo refreshCurrentCapture(DisplayInfo displayInfo, int attempts) {
        String lastError = null;
        for (int attempt = 0; attempt < Math.max(1, attempts); attempt++) {
            try {
                DisplayInfo info = queryCurrentCaptureScaleOptions();
                if (info != null && info.supportsScale()) {
                    return info;
                }
                lastError = info != null ? info.scaleStatusMessage : "Display scale is not available for this display";
                if (info == null) {
                    break;
                }
            } catch (HostHttpResponseException e) {
                lastError = e.getMessage();
                if (e.getErrorCode() == 501) {
                    break;
                }
            } catch (Exception e) {
                lastError = e.getMessage();
            }
            if (attempt + 1 < attempts) {
                try {
                    Thread.sleep(350L * (attempt + 1));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return displayInfo.withScaleStatusMessage(lastError);
    }

    /**
     * DPI options of the display this client's stream is capturing ({@code target=current}, Foundation
     * Sunshine since #1188). With several displays the host's primary one is often not the streamed one, so
     * this is what the in-stream DPI control should change.
     *
     * @return the display (with {@link DisplayInfo#currentCapture} set), or null when the host doesn't know the
     *         target: it then answers for its primary display without echoing {@code "target"}, and callers
     *         fall back to choosing a display themselves.
     * @throws HostHttpResponseException 409 while the stream's capture isn't up yet (or its display is gone),
     *         501 on hosts without DPI support
     */
    public DisplayInfo queryCurrentCaptureScaleOptions() throws IOException, JSONException {
        HttpUrl url = getCompleteUrl(getHttpsUrl(true), "display-scale-options", null).newBuilder()
                .addQueryParameter("target", "current")
                .build();
        JSONObject response = new JSONObject(openHttpGetJsonToString(httpClientLongConnectTimeout, url));
        if (!"current".equals(response.optString("target", ""))) {
            if (response.optInt("status_code", 200) == 501) {
                throw new HostHttpResponseException(501, response.optString("status_message", "Not implemented"));
            }
            return null;
        }
        if (!response.optBoolean("success", false)) {
            throw new HostHttpResponseException(response.optInt("status_code", 409),
                    response.optString("status_message", "No active video stream for this client"));
        }
        DisplayInfo parsed = parseScaleOptions(new DisplayInfo("", "", ""), response);
        return new DisplayInfo(parsed.displayName, parsed.friendlyName, parsed.deviceId,
                parsed.currentScalePercent, parsed.recommendedScalePercent, parsed.supportedScalePercents,
                parsed.scaleSetSupported, parsed.scaleStatusMessage, true);
    }

    private static boolean isSyntheticDisplayName(String name) {
        return name == null || name.isEmpty() || "virtual_fallback".equals(name)
                || name.matches("Display \\d+");
    }

    private DisplayInfo queryDisplayScaleOptions(DisplayInfo displayInfo, String queryDisplayName)
            throws IOException, JSONException {
        // Let OkHttp encode the parameters. Pre-encoding them with URLEncoder and then
        // passing the result through HttpUrl.Builder.query() double-encodes '%', so the
        // host receives e.g. "%5C%5C.%5CDISPLAY1" instead of "\\.\DISPLAY1", fails to
        // find the display and the client reports DPI scaling as unsupported.
        HttpUrl.Builder urlBuilder = getCompleteUrl(getHttpsUrl(true), "display-scale-options", null)
                .newBuilder();
        if (queryDisplayName != null && !queryDisplayName.isEmpty()) {
            urlBuilder.addQueryParameter("display_name", queryDisplayName);
        }
        if (displayInfo.deviceId != null && !displayInfo.deviceId.isEmpty()) {
            urlBuilder.addQueryParameter("device_id", displayInfo.deviceId);
        }

        JSONObject response = new JSONObject(openHttpGetJsonToString(httpClientLongConnectTimeout, urlBuilder.build()));
        if (!response.optBoolean("success", false)) {
            if (response.optInt("status_code", 200) == 501) {
                throw new HostHttpResponseException(501, response.optString("status_message", "Not implemented"));
            }
            return displayInfo.withScaleStatusMessage(response.optString("status_message", null));
        }
        return parseScaleOptions(displayInfo, response);
    }

    private static DisplayInfo parseScaleOptions(DisplayInfo displayInfo, JSONObject response) {
        Integer currentScalePercent = response.has("current_scale_percent")
                && !response.isNull("current_scale_percent")
                ? response.optInt("current_scale_percent") : null;
        Integer recommendedScalePercent = response.has("recommended_scale_percent")
                && !response.isNull("recommended_scale_percent")
                ? response.optInt("recommended_scale_percent") : null;
        ArrayList<Integer> supportedScalePercents = new ArrayList<Integer>();
        JSONArray scaleValues = response.optJSONArray("supported_scale_percents");
        if (scaleValues != null) {
            for (int i = 0; i < scaleValues.length(); i++) {
                if (!scaleValues.isNull(i)) {
                    supportedScalePercents.add(scaleValues.optInt(i));
                }
            }
        }
        boolean scaleSetSupported = response.optBoolean("scale_set_supported",
                !supportedScalePercents.isEmpty());
        String displayName = displayInfo.displayName;
        if (isSyntheticDisplayName(displayName)) {
            String hostName = response.optString("display_name", "");
            if (!hostName.isEmpty()) {
                displayName = hostName;
            }
        }
        String friendlyName = displayInfo.friendlyName;
        if (friendlyName == null || friendlyName.isEmpty()) {
            friendlyName = response.optString("friendly_name", "");
        }
        String deviceId = response.optString("device_id", "");
        if (deviceId.isEmpty()) {
            deviceId = displayInfo.deviceId;
        }
        return new DisplayInfo(displayName, friendlyName, deviceId,
                currentScalePercent, recommendedScalePercent, supportedScalePercents, scaleSetSupported,
                scaleSetSupported ? null : "Display scale is not available for this display");
    }

    /**
     * Like a plain GET but returns the body of a JSON error response
     * (Sunshine reports e.g. "Display not found" with a 404 status) instead of throwing,
     * so the caller can surface the host's status_message.
     */
    private String openHttpGetJsonToString(OkHttpClient client, HttpUrl completeUrl) throws IOException {
        Request request = new Request.Builder().url(completeUrl).get().build();
        try (Response response = performAndroidTlsHack(client).newCall(request).execute()) {
            ResponseBody body = response.body();
            String responseString = body != null ? body.string() : "";
            if (verbose) {
                LimeLog.info(completeUrl + " -> " + responseString);
            }
            if (response.isSuccessful() || looksLikeJsonObject(responseString)) {
                return responseString;
            }
            throw new HostHttpResponseException(response.code(), response.message());
        }
    }

    private static boolean looksLikeJsonObject(String value) {
        return value != null && value.trim().startsWith("{");
    }

    public List<String> getDisplayNames() throws IOException, XmlPullParserException {
        try {
            String jsonStr = openHttpConnectionToString(httpClientLongConnectTimeout, getHttpsUrl(true), "displays");
            JSONObject json = new JSONObject(jsonStr);
            if (json.optInt("status_code", 200) != 200) {
                throw new IOException("Failed to get displays: " + json.optString("status_message"));
            }

            JSONArray displaysArray = json.optJSONArray("displays");
            if (displaysArray == null) {
                return new ArrayList<String>();
            }

            ArrayList<String> names = new ArrayList<String>();
            for (int i = 0; i < displaysArray.length(); i++) {
                JSONObject display = displaysArray.getJSONObject(i);
                String displayName = display.optString("display_name", "");
                String friendlyName = display.optString("friendly_name", "");
                if (displayName.isEmpty()) {
                    displayName = "Display " + (i + 1);
                }
                
                if (!friendlyName.isEmpty() && !friendlyName.equals(displayName)) {
                    names.add(displayName + " (" + friendlyName + ")");
                } else {
                    names.add(displayName);
                }
            }
            return names;
        } catch (JSONException e) {
            throw new IOException("Failed to parse displays response: " + e.getMessage(), e);
        } catch (FileNotFoundException e) {
            return getDisplayNames(getServerInfo(true));
        }
    }
    
    public boolean supports4K(String serverInfo) throws XmlPullParserException, IOException {
        // Only allow 4K on GFE 3.x. GfeVersion wasn't present on very old versions of GFE.
        String gfeVersionStr = getXmlString(serverInfo, "GfeVersion", false);
        if (gfeVersionStr == null || gfeVersionStr.startsWith("2.")) {
            return false;
        }

        return true;
    }

    public static class DisplayScaleResult {
        public final boolean success;
        public final Integer currentScalePercent;
        public final boolean restartRequired;
        public final boolean effectiveImmediately;
        public final String message;

        public DisplayScaleResult(boolean success, Integer currentScalePercent, boolean restartRequired,
                                  boolean effectiveImmediately, String message) {
            this.success = success;
            this.currentScalePercent = currentScalePercent;
            this.restartRequired = restartRequired;
            this.effectiveImmediately = effectiveImmediately;
            this.message = message;
        }
    }

    public DisplayScaleResult setDisplayScale(DisplayInfo displayInfo, int scalePercent) throws IOException {
        if (displayInfo == null || !displayInfo.supportsScale()) {
            throw new IOException("Display scale is not supported");
        }

        JSONObject requestJson = new JSONObject();
        try {
            if (displayInfo.displayName != null && !displayInfo.displayName.isEmpty()) {
                requestJson.put("display_name", displayInfo.displayName);
            }
            if (displayInfo.deviceId != null && !displayInfo.deviceId.isEmpty()) {
                requestJson.put("device_id", displayInfo.deviceId);
            }
            if (displayInfo.currentCapture) {
                // The host then changes the display it is capturing for this client and ignores name and id.
                requestJson.put("target", "current");
            }
            requestJson.put("scale_percent", scalePercent);
        } catch (JSONException e) {
            throw new IOException("Failed to build display scale request", e);
        }

        try {
            String responseString = openHttpPostJsonAllowError(httpClientLongConnectTimeout, getHttpsUrl(true),
                    "display-scale", requestJson.toString());
            JSONObject response = new JSONObject(responseString);
            Integer currentScale = response.has("current_scale_percent") && !response.isNull("current_scale_percent")
                    ? response.optInt("current_scale_percent") : null;
            boolean success = response.optBoolean("success", false) && response.optInt("status_code", 200) == 200;
            return new DisplayScaleResult(success, currentScale,
                    response.optBoolean("restart_required", false),
                    response.optBoolean("effective_immediately", false),
                    response.optString("status_message", success ? "OK" : "Failed to set display scale"));
        } catch (JSONException e) {
            throw new IOException("Failed to parse display scale response", e);
        }
    }

    public int getCurrentGame(String serverInfo) throws IOException, XmlPullParserException {
        // GFE 2.8 started keeping currentgame set to the last game played. As a result, it no longer
        // has the semantics that its name would indicate. To contain the effects of this change as much
        // as possible, we'll force the current game to zero if the server isn't in a streaming session.
        if (getXmlString(serverInfo, "state", true).endsWith("_SERVER_BUSY")) {
            return Integer.parseInt(getXmlString(serverInfo, "currentgame", true));
        }
        else {
            return 0;
        }
    }

    public int getHttpsPort(String serverInfo) {
        try {
            return Integer.parseInt(getXmlString(serverInfo, "HttpsPort", true));
        } catch (XmlPullParserException e) {
            LimeLog.warning(e);
            return DEFAULT_HTTPS_PORT;
        } catch (IOException e) {
            LimeLog.warning(e);
            return DEFAULT_HTTPS_PORT;
        }
    }

    public int getExternalPort(String serverInfo) {
        // This is an extension which is not present in GFE. It is present for Sunshine to be able
        // to support dynamic HTTP WAN ports without requiring the user to manually enter the port.
        try {
            return Integer.parseInt(getXmlString(serverInfo, "ExternalPort", true));
        } catch (XmlPullParserException e) {
            // Expected on non-Sunshine servers
            return baseUrlHttp.port();
        } catch (IOException e) {
            LimeLog.warning(e);
            return baseUrlHttp.port();
        }
    }

    /**
     * Get an app by ID
     * @param appId The ID of the app
     * @see #getAppByName(String) for alternative.
     * @return app details, or null if no app with that ID exists
     */
    public NvApp getAppById(int appId) throws IOException, XmlPullParserException {
        LinkedList<NvApp> appList = getAppList();
        for (NvApp appFromList : appList) {
            if (appFromList.getAppId() == appId) {
                return appFromList;
            }
        }
        return null;
    }

    /**
     * Get an app by name
     * NOTE: It is perfectly valid for multiple apps to have the same name,
     * this function will only return the first one it finds.
     * Consider using getAppById instead.
     * @param appName The name of the app
     * @see #getAppById(int) for alternative.
     * @return app details, or null if no app with that name exists
     */
    public NvApp getAppByName(String appName) throws IOException, XmlPullParserException {
        LinkedList<NvApp> appList = getAppList();
        for (NvApp appFromList : appList) {
            if (appFromList.getAppName().equalsIgnoreCase(appName)) {
                return appFromList;
            }
        }
        return null;
    }

    public PairingManager getPairingManager() {
        return pm;
    }
    
    public static LinkedList<NvApp> getAppListByReader(Reader r) throws XmlPullParserException, IOException {
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(true);
        XmlPullParser xpp = factory.newPullParser();

        xpp.setInput(r);
        int eventType = xpp.getEventType();
        LinkedList<NvApp> appList = new LinkedList<NvApp>();
        Stack<String> currentTag = new Stack<String>();
        boolean rootTerminated = false;

        while (eventType != XmlPullParser.END_DOCUMENT) {
            switch (eventType) {
            case (XmlPullParser.START_TAG):
                if (xpp.getName().equals("root")) {
                    verifyResponseStatus(xpp);
                }
                currentTag.push(xpp.getName());
                if (xpp.getName().equals("App")) {
                    appList.addLast(new NvApp());
                }
                break;
            case (XmlPullParser.END_TAG):
                currentTag.pop();
                if (xpp.getName().equals("root")) {
                    rootTerminated = true;
                }
                break;
            case (XmlPullParser.TEXT):
                NvApp app = appList.getLast();
                if (currentTag.peek().equals("AppTitle")) {
                    app.setAppName(xpp.getText());
                } else if (currentTag.peek().equals("ID")) {
                    app.setAppId(xpp.getText());
                } else if (currentTag.peek().equals("IsHdrSupported")) {
                    app.setHdrSupported(xpp.getText().equals("1"));
                }
                break;
            }
            eventType = xpp.next();
        }
        
        // Throw a malformed XML exception if we've not seen the root tag ended
        if (!rootTerminated) {
            throw new XmlPullParserException("Malformed XML: Root tag was not terminated");
        }
        
        // Ensure that all apps in the list are initialized
        ListIterator<NvApp> i = appList.listIterator();
        while (i.hasNext()) {
            NvApp app = i.next();
            
            // Remove uninitialized apps
            if (!app.isInitialized()) {
                LimeLog.warning("GFE returned incomplete app: "+app.getAppId()+" "+app.getAppName());
                i.remove();
            }
        }
        
        return appList;
    }
    
    public String getAppListRaw() throws IOException {
        return openHttpConnectionToString(httpClientLongConnectTimeout, getHttpsUrl(true), "applist");
    }
    
    public LinkedList<NvApp> getAppList() throws HostHttpResponseException, IOException, XmlPullParserException {
        if (verbose) {
            // Use the raw function so the app list is printed
            return getAppListByReader(new StringReader(getAppListRaw()));
        }
        else {
            try (final ResponseBody resp = openHttpConnection(httpClientLongConnectTimeout, getHttpsUrl(true), "applist")) {
                return getAppListByReader(new InputStreamReader(resp.byteStream()));
            }
        }
    }

    String executePairingCommand(String additionalArguments, boolean enableReadTimeout) throws HostHttpResponseException, IOException {
        return openHttpConnectionToString(enableReadTimeout ? httpClientLongConnectTimeout : httpClientLongConnectNoReadTimeout,
                baseUrlHttp, "pair", "devicename=roth&updateState=1&" + additionalArguments);
    }

    String executePairingChallenge() throws HostHttpResponseException, IOException {
        return openHttpConnectionToString(httpClientLongConnectTimeout, getHttpsUrl(true),
                "pair", "devicename=roth&updateState=1&phrase=pairchallenge");
    }

    public void unpair() throws IOException {
        openHttpConnectionToString(httpClientLongConnectTimeout, baseUrlHttp, "unpair");
    }

    /**
     * Withdraws this client's pairing request from the host, so pairing again right away is not
     * refused while the host still waits for the PIN of the abandoned one. Sunshine drops a
     * pairing session on any step out of order: a challenge before the PIN is one. Errors are
     * the caller's to ignore.
     */
    public void abandonPairing() throws IOException {
        openHttpConnectionToString(httpClientShortConnectTimeout, baseUrlHttp, "pair",
                "devicename=roth&updateState=1&clientchallenge=00");
    }

    private volatile boolean requestsCancelled;
    private volatile Socket certProbeSocket;

    /**
     * Aborts every request in flight on this instance, the PIN wait of a pairing among them, and
     * fails the ones made afterwards: the thread blocked in it returns at once with an IOException.
     */
    public void cancelRequests() {
        requestsCancelled = true;
        // Every client here is derived from this one and shares its dispatcher.
        httpClientLongConnectTimeout.dispatcher().cancelAll();
        Socket probe = certProbeSocket;
        if (probe != null) {
            try {
                probe.close();
            } catch (IOException ignored) {
            }
        }
    }

    boolean isCancelled() {
        return requestsCancelled;
    }

    /**
     * The certificate the host presents on its HTTPS port. Pairing uses it when the answer to
     * getservercert, which carries the same certificate, got lost on the way. It is not trusted
     * for that: the rest of the pairing proves the host has its key and knows the PIN, and fails
     * against any other certificate.
     */
    X509Certificate fetchServerCertificate() throws IOException {
        if (requestsCancelled) {
            throw new IOException("Canceled");
        }
        final X509Certificate[] presented = new X509Certificate[1];
        X509TrustManager recorder = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
            public void checkClientTrusted(X509Certificate[] certs, String authType) throws CertificateException {
                throw new CertificateException("Not a server");
            }
            public void checkServerTrusted(X509Certificate[] certs, String authType) {
                if (certs != null && certs.length > 0) {
                    presented[0] = certs[0];
                }
            }
        };
        HttpUrl https = getHttpsUrl(true);
        SSLSocketFactory factory;
        try {
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(new KeyManager[] { keyManager }, new TrustManager[] { recorder }, new SecureRandom());
            factory = sc.getSocketFactory();
        } catch (NoSuchAlgorithmException | KeyManagementException e) {
            throw new IOException(e);
        }
        try (Socket raw = new Socket(Proxy.NO_PROXY)) {
            certProbeSocket = raw;
            if (requestsCancelled) {
                throw new IOException("Canceled");
            }
            raw.connect(new InetSocketAddress(https.host(), https.port()), LONG_CONNECTION_TIMEOUT);
            raw.setSoTimeout(READ_TIMEOUT);
            try (SSLSocket tls = (SSLSocket) factory.createSocket(raw, https.host(), https.port(), true)) {
                tls.startHandshake();
            } catch (IOException e) {
                // A host may end the handshake over our client certificate, which it sees after
                // sending its own.
                if (presented[0] == null) {
                    throw e;
                }
            }
        } finally {
            certProbeSocket = null;
        }
        return presented[0];
    }
    
    public InputStream getBoxArt(NvApp app) throws IOException {
        ResponseBody resp = openHttpConnection(httpClientLongConnectTimeout, getHttpsUrl(true), "appasset", "appid=" + app.getAppId() + "&AssetType=2&AssetIdx=0");
        return resp.byteStream();
    }
    
    public int getServerMajorVersion(String serverInfo) throws XmlPullParserException, IOException {
        return getServerAppVersionQuad(serverInfo)[0];
    }
    
    public int[] getServerAppVersionQuad(String serverInfo) throws XmlPullParserException, IOException {
        String serverVersion = getServerVersion(serverInfo);
        if (serverVersion == null) {
            throw new IllegalArgumentException("Missing server version field");
        }
        String[] serverVersionSplit = serverVersion.split("\\.");
        if (serverVersionSplit.length != 4) {
            throw new IllegalArgumentException("Malformed server version field: "+serverVersion);
        }
        int[] ret = new int[serverVersionSplit.length];
        for (int i = 0; i < ret.length; i++) {
            ret[i] = Integer.parseInt(serverVersionSplit[i]);
        }
        return ret;
    }

    final private static char[] hexArray = "0123456789ABCDEF".toCharArray();
    private static String bytesToHex(byte[] bytes) {
        char[] hexChars = new char[bytes.length * 2];
        for ( int j = 0; j < bytes.length; j++ ) {
            int v = bytes[j] & 0xFF;
            hexChars[j * 2] = hexArray[v >>> 4];
            hexChars[j * 2 + 1] = hexArray[v & 0x0F];
        }
        return new String(hexChars);
    }
    
    public boolean launchApp(ConnectionContext context, String verb, int appId, boolean enableHdr) throws IOException, XmlPullParserException {
        // Using an FPS value over 60 causes SOPS to default to 720p60,
        // so force it to 0 to ensure the correct resolution is set. We
        // used to use 60 here but that locked the frame rate to 60 FPS
        // on GFE 3.20.3.
        int fps = context.isNvidiaServerSoftware && context.streamConfig.getLaunchRefreshRate() > 60 ?
                0 : context.streamConfig.getLaunchRefreshRate();

        boolean enableSops = context.streamConfig.getSops();
        if (context.isNvidiaServerSoftware) {
            // Using an unsupported resolution (not 720p, 1080p, or 4K) causes
            // GFE to force SOPS to 720p60. This is fine for < 720p resolutions like
            // 360p or 480p, but it is not ideal for 1440p and other resolutions.
            // When we detect an unsupported resolution, disable SOPS unless it's under 720p.
            // FIXME: Detect support resolutions using the serverinfo response, not a hardcoded list
            if (context.negotiatedWidth * context.negotiatedHeight > 1280 * 720 &&
                    context.negotiatedWidth * context.negotiatedHeight != 1920 * 1080 &&
                    context.negotiatedWidth * context.negotiatedHeight != 3840 * 2160) {
                LimeLog.info("Disabling SOPS due to non-standard resolution: "+context.negotiatedWidth+"x"+context.negotiatedHeight);
                enableSops = false;
            }
        }

        String launchQuery = "appid=" + appId +
            "&mode=" + context.negotiatedWidth + "x" + context.negotiatedHeight + "x" + fps +
            "&additionalStates=1&sops=" + (enableSops ? 1 : 0) +
            "&rikey="+bytesToHex(context.riKey.getEncoded()) +
            "&rikeyid="+context.riKeyId +
            (!enableHdr ? "" : "&hdrMode=1&clientHdrCapVersion=0&clientHdrCapSupportedFlagsInUint32=0&clientHdrCapMetaDataId=NV_STATIC_METADATA_TYPE_1&clientHdrCapDisplayData=0x0x0x0x0x0x0x0x0x0x0" +
                    context.streamConfig.getHdrBrightnessQuery()) +
            "&localAudioPlayMode=" + (context.streamConfig.getPlayLocalAudio() ? 1 : 0) +
            "&surroundAudioInfo=" + context.streamConfig.getAudioConfiguration().getSurroundAudioInfo() +
            "&remoteControllersBitmap=" + context.streamConfig.getAttachedGamepadMask() +
            "&gcmap=" + context.streamConfig.getAttachedGamepadMask() +
            "&gcpersist="+(context.streamConfig.getPersistGamepadsAfterDisconnect() ? 1 : 0) +
            MoonBridge.getLaunchUrlQueryParameters();
        String xmlStr = openHttpConnectionToString(httpClientLongConnectNoReadTimeout, getHttpsUrl(true), verb,
                StreamEnhancement.appendLaunchQuery(launchQuery, context));
        if ((verb.equals("launch") && !getXmlString(xmlStr, "gamesession", true).equals("0") ||
                (verb.equals("resume") && !getXmlString(xmlStr, "resume", true).equals("0")))) {
            // sessionUrl0 will be missing for older GFE versions
            context.rtspSessionUrl = getXmlString(xmlStr, "sessionUrl0", false);
            return true;
        }
        else {
            return false;
        }
    }
    
    public boolean quitApp() throws IOException, XmlPullParserException {
        String xmlStr = openHttpConnectionToString(httpClientLongConnectNoReadTimeout, getHttpsUrl(true), "cancel");
        if (getXmlString(xmlStr, "cancel", true).equals("0")) {
            return false;
        }

        // Newer GFE versions will just return success even if quitting fails
        // if we're not the original requestor.
        if (getCurrentGame(getServerInfo(true)) != 0) {
            // Generate a synthetic GfeResponseException letting the caller know
            // that they can't kill someone else's stream.
            throw new HostHttpResponseException(599, "");
        }

        return true;
    }

    public boolean setBitrate(int bitrateKbps) throws IOException, XmlPullParserException {
        String xmlStr = openHttpConnectionToString(httpClientLongConnectNoReadTimeout, getHttpsUrl(true),
                "bitrate", "bitrate=" + bitrateKbps);
        return !getXmlString(xmlStr, "bitrate", true).equals("0");
    }

    /**
     * Foundation Sunshine: hosts with this endpoint change the bitrate of a running stream.
     * @return the host's bitrate limit in Kbps (0 for none), or -1 when the host has no such endpoint
     */
    public int getRuntimeBitrateLimit() throws IOException {
        HttpUrl url = getHttpsUrl(true).newBuilder().addPathSegments("api/abr/capabilities").build();
        Request request = new Request.Builder().url(url).get().build();
        try (Response response = performAndroidTlsHack(httpClientLongConnectTimeout).newCall(request).execute()) {
            ResponseBody body = response.body();
            if (response.code() == 404) {
                return -1;
            }
            if (!response.isSuccessful() || body == null) {
                throw new HostHttpResponseException(response.code(), response.message());
            }
            JSONObject json = new JSONObject(body.string());
            return json.optBoolean("supported", false) ? Math.max(0, json.optInt("hostMaxBitrate", 0)) : -1;
        } catch (JSONException e) {
            throw new IOException("Failed to parse bitrate capabilities: " + e.getMessage(), e);
        }
    }

    public boolean rotateDisplay(int angle, String displayName) throws IOException, XmlPullParserException {
        String query = "angle=" + angle;
        if (displayName != null && !displayName.trim().isEmpty()) {
            query += "&display_name=" + displayName.trim();
        }
        try {
            String jsonStr = openHttpConnectionToString(httpClientLongConnectTimeout, getHttpsUrl(true),
                    "rotate-display", query);
            JSONObject json = new JSONObject(jsonStr);
            return json.optInt("status_code", 0) == 200 && json.optBoolean("success", false);
        } catch (JSONException e) {
            throw new IOException("Failed to parse rotate display response: " + e.getMessage(), e);
        }
    }
}

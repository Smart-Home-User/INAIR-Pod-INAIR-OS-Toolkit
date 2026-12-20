package app.inairos.toolkit;

import android.app.Instrumentation;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

final class CastAuth1032Checks {
    private final Instrumentation host;
    private final Date now = new Date(1780315200000L);
    private final byte[] nonce = new byte[16];
    private int passed;

    CastAuth1032Checks(Instrumentation host) { this.host = host; }

    private byte[] vector(String name) throws Exception {
        try (InputStream in = host.getContext().getAssets().open("cast-auth-1032/" + name)) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            for (int n; (n = in.read(buf)) != -1;) data.write(buf, 0, n);
            return data.toByteArray();
        }
    }

    private void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        passed++;
    }

    private interface Case { void run() throws Exception; }
    private void rejected(String name, Case test) throws Exception {
        try { test.run(); } catch (java.io.IOException | java.security.GeneralSecurityException expected) {
            passed++;
            return;
        }
        throw new AssertionError("Accepted " + name);
    }

    String referenceChains(String[] encoded) throws Exception {
        CastReceiverAuth.Trust production = CastReceiverAuth.trust();
        for (String chain : encoded) {
            byte[] pem = android.util.Base64.decode(chain, android.util.Base64.DEFAULT);
            java.security.cert.CertificateFactory factory = java.security.cert.CertificateFactory.getInstance("X.509");
            java.util.ArrayList<X509Certificate> certificates = new java.util.ArrayList<>();
            for (java.security.cert.Certificate cert : factory.generateCertificates(new java.io.ByteArrayInputStream(pem)))
                certificates.add((X509Certificate)cert);
            X509Certificate leaf = certificates.remove(0);
            List<X509Certificate> path = CastReceiverAuth.validatePath(leaf,certificates,production.devices(),new Date(1459468800000L));
            check(path.size() >= 2 && production.devices().contains(path.get(path.size()-1)), "Public receiver chain");
        }
        return "PASS: three public Open Screen receiver chains at the reference verification date";
    }

    String run() throws Exception {
        for (int i = 0; i < nonce.length; i++) nonce[i] = (byte)i;
        X509Certificate tls = CastReceiverAuth.certificate(vector("tls"));
        X509Certificate longTls = CastReceiverAuth.certificate(vector("long-tls"));
        CastReceiverAuth.Trust test = new CastReceiverAuth.Trust(
                List.of(CastReceiverAuth.certificate(vector("root"))), CastReceiverAuth.certificate(vector("crl-root")));
        CastReceiverAuth.Trust production = CastReceiverAuth.trust();
        check(production.devices().size() == 2, "Packaged production anchors");
        byte[] response = vector("with-list");
        String identity = CastReceiverAuth.verify(response, nonce, tls, now, test);
        check(identity.length() == 43, "Verified receiver key identity");
        for (String name : List.of("with-list","wrong-range")) {
            check(identity.equals(CastReceiverAuth.verify(vector(name), nonce, tls, now, test)), name);
        }
        for (String name : List.of("valid","bad-list-signature","expired-list","revoked-leaf","revoked-issuer",
                "revoked-range","no-sign-usage","ca-as-device","duplicate-nonce","legacy-digest")) {
            rejected(name, () -> CastReceiverAuth.verify(vector(name), nonce, tls, now, test));
        }
        rejected("untrusted root", () -> CastReceiverAuth.verify(response, nonce, tls, now, production));
        rejected("different nonce", () -> CastReceiverAuth.verify(response, new byte[16], tls, now, test));
        rejected("TLS credential mismatch", () -> CastReceiverAuth.verify(vector("long-peer"), nonce, tls, now, test));
        rejected("overlong TLS credential", () -> CastReceiverAuth.verify(vector("long-peer"), nonce, longTls, now, test));
        rejected("expired TLS credential", () -> CastReceiverAuth.verify(response, nonce, tls, new Date(now.getTime()+864000000L), test));
        rejected("truncated reply", () -> CastReceiverAuth.verify(Arrays.copyOf(response, response.length-1), nonce, tls, now, test));
        CastProto challenge = new CastProto(CastReceiverAuth.challenge(nonce));
        check(challenge.number(5,-1)==1 && challenge.text(2).equals("sender-0") && challenge.text(3).equals("receiver-0")
                && challenge.text(4).equals(CastReceiverAuth.NS), "Binary platform challenge");
        CastProto payload = new CastProto(new CastProto(challenge.bytes(7)).bytes(1));
        check(payload.number(3,0)==1 && Arrays.equals(nonce,payload.bytes(2)), "Fresh nonce and SHA-256");
        byte[] wrongRoute = response.clone();
        int route = new String(response, StandardCharsets.ISO_8859_1).indexOf("receiver-0");
        wrongRoute[route] = 'x';
        rejected("wrong platform route", () -> CastReceiverAuth.verify(wrongRoute, nonce, tls, now, test));
        return "PASS: " + passed + " offline Cast authentication checks";
    }
}


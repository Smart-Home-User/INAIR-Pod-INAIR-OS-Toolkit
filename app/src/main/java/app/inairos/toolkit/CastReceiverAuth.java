package app.inairos.toolkit;

import java.io.*;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

/** Verifies Cast device credentials and binds them to this socket before any status or control traffic. */
final class CastReceiverAuth {
    static final String NS = CastWire.PREFIX + "tp.deviceauth";
    static final class Unverified extends IOException {
        Unverified(Exception cause) { super("Cast receiver could not be verified", cause); }
    }
    private static final SecureRandom RANDOM = new SecureRandom();
    private static volatile Trust productionTrust;

    record Trust(List<X509Certificate> devices, X509Certificate revocationRoot) {}

    static Trust trust() throws Exception {
        Trust value = productionTrust;
        if (value != null) return value;
        synchronized (CastReceiverAuth.class) {
            if (productionTrust == null) productionTrust = new Trust(
                    List.of(root("cast"), root("eureka")), root("revocation"));
            return productionTrust;
        }
    }

    private static X509Certificate root(String name) throws Exception {
        try (InputStream in = CastReceiverAuth.class.getResourceAsStream("cast-trust/" + name + ".der")) {
            if (in == null) throw new IOException("Cast trust anchor unavailable");
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
    }

    static String authenticate(DataInputStream in, DataOutputStream out, X509Certificate peer) throws Exception {
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        byte[] request = challenge(nonce);
        out.writeInt(request.length);
        out.write(request);
        out.flush();
        int length = in.readInt();
        if (length <= 0 || length > CastProto.MAX_FRAME) throw CastProto.invalid();
        byte[] frame = new byte[length];
        in.readFully(frame);
        try {
            return verify(frame, nonce, peer, new Date(), trust());
        } catch (Exception invalid) {
            throw new Unverified(invalid);
        }
    }

    static byte[] challenge(byte[] nonce) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        CastProto.put(body, 2, nonce);
        body.write(24); body.write(1); // SHA-256
        ByteArrayOutputStream auth = new ByteArrayOutputStream();
        CastProto.put(auth, 1, body.toByteArray());
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        frame.write(8); frame.write(0);
        CastWire.field(frame, 2, "sender-0");
        CastWire.field(frame, 3, "receiver-0");
        CastWire.field(frame, 4, NS);
        frame.write(40); frame.write(1); // binary payload
        CastProto.put(frame, 7, auth.toByteArray());
        return frame.toByteArray();
    }

    static String verify(byte[] frame, byte[] nonce, X509Certificate peer, Date now, Trust trust) throws Exception {
        CastProto envelope = new CastProto(frame);
        if (envelope.number(1, -1) != 0 || envelope.number(5, -1) != 1
                || !"receiver-0".equals(envelope.text(2)) || !"sender-0".equals(envelope.text(3))
                || !NS.equals(envelope.text(4)) || envelope.optional(6) != null
                || envelope.number(8, 0) != 0 || envelope.number(9, 0) != 0) throw CastProto.invalid();
        CastProto auth = new CastProto(envelope.bytes(7));
        if (auth.optional(1) != null || auth.optional(3) != null) throw CastProto.invalid();
        CastProto reply = new CastProto(auth.bytes(2));
        if (reply.number(4, 1) != 1 || reply.number(6, 0) != 1
                || nonce.length != 16 || !MessageDigest.isEqual(nonce, reply.bytes(5))) throw CastProto.invalid();

        peer.checkValidity(now);
        if (peer.getNotAfter().getTime() - now.getTime() > 4L * 24 * 60 * 60 * 1000) throw CastProto.invalid();
        X509Certificate leaf = certificate(reply.bytes(2));
        List<X509Certificate> issuers = new ArrayList<>();
        for (byte[] issuer : reply.repeated(3, 5)) issuers.add(certificate(issuer));
        List<X509Certificate> path = validatePath(leaf, issuers, trust.devices, now);
        verifySignature(leaf, reply.bytes(1), nonce, peer.getEncoded());
        CastRevocation.check(reply.bytes(7), trust.revocationRoot, path, now);
        return android.util.Base64.encodeToString(sha256(leaf.getPublicKey().getEncoded()),
                android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
    }

    static List<X509Certificate> validatePath(X509Certificate leaf, List<X509Certificate> issuers,
                                              List<X509Certificate> roots, Date now) throws Exception {
        boolean[] usage = leaf.getKeyUsage();
        if (leaf.getBasicConstraints() >= 0 || usage == null || usage.length == 0 || !usage[0]
                || !(leaf.getPublicKey() instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < 2048) {
            throw new GeneralSecurityException("Invalid Cast signing credential");
        }
        List<X509Certificate> path = new ArrayList<>();
        path.add(leaf);
        X509Certificate child = leaf;
        // Build from only the supplied certificates and the bundled roots. No network issuer lookups.
        while (true) {
            for (X509Certificate root : roots) {
                if (!root.getSubjectX500Principal().equals(child.getIssuerX500Principal())) continue;
                PKIXParameters params = new PKIXParameters(Collections.singleton(new TrustAnchor(root, null)));
                params.setDate(now);
                params.setRevocationEnabled(false); // Cast uses its own signed revocation format.
                CertPathValidator.getInstance("PKIX").validate(
                        CertificateFactory.getInstance("X.509").generateCertPath(path), params);
                path.add(root);
                return path;
            }
            X509Certificate next = null;
            for (X509Certificate candidate : issuers) {
                if (!candidate.getSubjectX500Principal().equals(child.getIssuerX500Principal())
                        || path.contains(candidate)) continue;
                if (next != null) throw CastProto.invalid();
                next = candidate;
            }
            if (next == null) throw new GeneralSecurityException("Untrusted Cast signing credential");
            path.add(next);
            child = next;
        }
    }

    static X509Certificate certificate(byte[] der) throws Exception {
        if (der.length > 16384) throw CastProto.invalid();
        ByteArrayInputStream in = new ByteArrayInputStream(der);
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        if (in.available() != 0 || !Arrays.equals(der, cert.getEncoded())) throw CastProto.invalid();
        return cert;
    }

    static byte[] sha256(byte[] data) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    static void verifySignature(X509Certificate signer, byte[] signature, byte[]... parts) throws Exception {
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(signer);
        for (byte[] part : parts) verifier.update(part);
        if (!verifier.verify(signature)) throw new GeneralSecurityException("Invalid Cast signature");
    }
}


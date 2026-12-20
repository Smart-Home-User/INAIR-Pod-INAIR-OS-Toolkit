package app.inairos.toolkit;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** Google Cast supplies a signed protobuf revocation list, independent of Web PKI. */
final class CastRevocation {
    private CastRevocation() {}

    static void check(byte[] bundle, X509Certificate root, List<X509Certificate> path, Date now) throws Exception {
        List<byte[]> lists = new CastProto(bundle).repeated(1, 8);
        boolean verified = false;
        for (byte[] entry : lists) {
            CastProto crl = new CastProto(entry);
            byte[] encoded = crl.bytes(1);
            CastProto body = new CastProto(encoded);
            if (body.number(1, 0) != 0) continue;
            X509Certificate signer = CastReceiverAuth.certificate(crl.bytes(2));
            CastReceiverAuth.validatePath(signer, List.of(), List.of(root), now);
            CastReceiverAuth.verifySignature(signer, crl.bytes(3), encoded);
            long start = body.number(2, -1), end = body.number(3, -1), seconds = now.getTime() / 1000;
            if (start < 0 || start > seconds || seconds > end) throw CastProto.invalid();
            checkChain(body, path);
            verified = true;
        }
        if (!verified) throw CastProto.invalid();
    }

    private static void checkChain(CastProto list, List<X509Certificate> path) throws Exception {
        List<byte[]> publicKeys = new ArrayList<>();
        for (X509Certificate cert : path) publicKeys.add(CastReceiverAuth.sha256(cert.getPublicKey().getEncoded()));
        for (byte[] key : list.repeated(4, 2048)) {
            if (key.length != 32) throw CastProto.invalid();
            for (byte[] credential : publicKeys) {
                if (MessageDigest.isEqual(key, credential)) throw new GeneralSecurityException("Revoked Cast credential");
            }
        }
        for (byte[] encoded : list.repeated(5, 2048)) {
            CastProto range = new CastProto(encoded);
            byte[] issuer = range.bytes(1);
            long first = range.number(2, 0), last = range.number(3, 0);
            if (issuer.length != 32 || Long.compareUnsigned(first, last) > 0) throw CastProto.invalid();
            for (int i = 1; i < path.size(); i++) {
                if (!MessageDigest.isEqual(issuer, publicKeys.get(i))) continue;
                BigInteger serial = path.get(i - 1).getSerialNumber();
                if (serial.signum() >= 0 && serial.bitLength() <= 64
                        && Long.compareUnsigned(serial.longValue(), first) >= 0
                        && Long.compareUnsigned(serial.longValue(), last) <= 0) {
                    throw new GeneralSecurityException("Revoked Cast credential");
                }
            }
        }
    }
}


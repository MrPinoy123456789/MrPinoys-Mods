package chartercurrency.core;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Votifier wire formats, so any server list can send votes (owner, 2026-11-29: our vote flow, one Vote Key a vote).
 *
 * <p>On connect the server says {@code VOTIFIER 2 <challenge>\n}. A version 1 sender ignores the challenge and sends
 * one 256 byte block, RSA encrypted with our public key, that reads {@code VOTE\nservice\nusername\naddress\ntimestamp}.
 * A version 2 (NuVotifier) sender starts with the two bytes {@code 0x733A}, a two byte length, then JSON
 * {@code {"payload": "<json>", "signature": "<base64 HMAC-SHA256 of payload>"}}, the payload holding serviceName,
 * username, address, timestamp and our challenge. The token for the HMAC is the service's own, else "default".
 */
public final class VoteProtocol {

    /** The two bytes a version 2 message starts with. */
    public static final int V2_MAGIC = 0x733A;
    /** A version 1 block: one RSA 2048 block. */
    public static final int V1_BLOCK = 256;

    /** One vote as a list sent it. */
    public record Vote(String service, String username, String address, String timestamp) {
    }

    private VoteProtocol() {
    }

    public static String greeting(String challenge) {
        return "VOTIFIER 2 " + challenge + "\n";
    }

    public static boolean isV2(int firstTwoBytes) {
        return firstTwoBytes == V2_MAGIC;
    }

    /** A version 1 block, decrypted. Throws when it does not decrypt or is not a vote. */
    public static Vote parseV1(byte[] block, PrivateKey key) throws Exception {
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.DECRYPT_MODE, key);
        String text = new String(rsa.doFinal(block), StandardCharsets.UTF_8);
        String[] lines = text.split("\n", -1);
        if (lines.length < 5 || !lines[0].trim().equals("VOTE")) throw new IllegalArgumentException("not a vote");
        return vote(lines[1].trim(), lines[2].trim(), lines[3].trim(), lines[4].trim());
    }

    /** A version 2 message (the JSON after the magic and length). Throws when it is not signed with our token. */
    public static Vote parseV2(String message, Map<String, String> tokens, String challenge) throws Exception {
        Map<String, String> outer = flatJson(message);
        String payload = outer.get("payload");
        String signature = outer.get("signature");
        if (payload == null || signature == null) throw new IllegalArgumentException("no payload or signature");
        Map<String, String> p = flatJson(payload);
        String service = p.getOrDefault("serviceName", "");
        String token = token(tokens, service);
        if (token == null || token.isBlank()) throw new IllegalArgumentException("no token for " + printable(service));
        byte[] want = hmac(token, payload);
        byte[] got = Base64.getDecoder().decode(signature);
        if (!MessageDigest.isEqual(want, got)) throw new IllegalArgumentException("bad signature from " + printable(service));
        if (challenge == null || !challenge.equals(p.get("challenge"))) {
            throw new IllegalArgumentException("wrong challenge from " + printable(service));
        }
        return vote(service, p.getOrDefault("username", ""), p.getOrDefault("address", ""),
                p.getOrDefault("timestamp", ""));
    }

    /**
     * The token a service signs with (review 2026-11-29): its own, matched in any case, when it has one; "default"
     * only for a service with none, so the default token can never speak for a site that has its own.
     */
    public static String token(Map<String, String> tokens, String service) {
        if (tokens == null) return null;
        for (Map.Entry<String, String> e : tokens.entrySet()) {
            if (e.getKey() != null && !e.getKey().equalsIgnoreCase("default") && e.getKey().equalsIgnoreCase(service)) {
                return e.getValue();
            }
        }
        return tokens.get("default");
    }

    /** Text from a packet, safe for a log line: control characters gone, at most 64 characters. */
    public static String printable(String s) {
        if (s == null) return "";
        String clean = s.replaceAll("\\p{Cntrl}", "");
        return clean.length() > 64 ? clean.substring(0, 64) + "..." : clean;
    }

    private static Vote vote(String service, String username, String address, String timestamp) {
        if (username.isBlank() || username.length() > 32) throw new IllegalArgumentException("bad username");
        return new Vote(service, username, address, timestamp);
    }

    public static byte[] hmac(String token, String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    }

    public static String ok() {
        return "{\"status\":\"ok\"}\r\n";
    }

    public static String error(String cause) {
        return "{\"status\":\"error\",\"cause\":\"" + escape(cause) + "\",\"error\":\"" + escape(cause) + "\"}\r\n";
    }

    // ---- keys ----

    public static KeyPair newKeys() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        return gen.generateKeyPair();
    }

    /** The public key as list sites ask for it: base64 of the X.509 form, one line. */
    public static String encode(PublicKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    public static String encode(PrivateKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    /** The classic Votifier public.key: base64 X.509, one line; PEM header lines and line breaks are allowed. */
    public static PublicKey publicKey(String base64) throws Exception {
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(clean(base64))));
    }

    /** The classic Votifier private.key: base64 PKCS8; PEM header lines and line breaks are allowed. */
    public static PrivateKey privateKey(String base64) throws Exception {
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(clean(base64))));
    }

    /** True when the two keys are one pair: a test block encrypted with the public one decrypts with the private. */
    public static boolean pair(PublicKey pub, PrivateKey priv) {
        try {
            Cipher enc = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            enc.init(Cipher.ENCRYPT_MODE, pub);
            byte[] block = enc.doFinal("VOTE".getBytes(StandardCharsets.UTF_8));
            Cipher dec = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            dec.init(Cipher.DECRYPT_MODE, priv);
            return new String(dec.doFinal(block), StandardCharsets.UTF_8).equals("VOTE");
        } catch (Exception e) {
            return false;
        }
    }

    private static String clean(String text) {
        StringBuilder b = new StringBuilder();
        for (String line : text.split("\\R")) {
            if (line.startsWith("-----")) continue;
            b.append(line.replaceAll("\\s", ""));
        }
        return b.toString();
    }

    // ---- a flat JSON object: string, number, true, false and null values only ----

    /** Reads {@code {"a": "x", "b": 1}} into strings. Nested objects or arrays are refused. */
    public static Map<String, String> flatJson(String s) {
        Map<String, String> out = new LinkedHashMap<>();
        int[] i = {skip(s, 0)};
        expect(s, i, '{');
        if (peek(s, i) == '}') {
            i[0]++;
            return out;
        }
        while (true) {
            String key = string(s, i);
            expect(s, i, ':');
            char c = peek(s, i);
            String value;
            if (c == '"') {
                value = string(s, i);
            } else {
                int start = i[0];
                while (i[0] < s.length() && ",} \t\r\n".indexOf(s.charAt(i[0])) < 0) i[0]++;
                value = s.substring(start, i[0]);
                if (value.isEmpty() || value.startsWith("{") || value.startsWith("[")) {
                    throw new IllegalArgumentException("not a flat object");
                }
                if (value.equals("null")) value = null;
            }
            out.put(key, value);
            char next = peek(s, i);
            i[0]++;
            if (next == '}') return out;
            if (next != ',') throw new IllegalArgumentException("bad JSON at " + i[0]);
        }
    }

    private static int skip(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    private static char peek(String s, int[] i) {
        i[0] = skip(s, i[0]);
        if (i[0] >= s.length()) throw new IllegalArgumentException("JSON ends early");
        return s.charAt(i[0]);
    }

    private static void expect(String s, int[] i, char c) {
        if (peek(s, i) != c) throw new IllegalArgumentException("expected " + c + " at " + i[0]);
        i[0]++;
    }

    private static String string(String s, int[] i) {
        expect(s, i, '"');
        StringBuilder b = new StringBuilder();
        while (true) {
            if (i[0] >= s.length()) throw new IllegalArgumentException("string ends early");
            char c = s.charAt(i[0]++);
            if (c == '"') return b.toString();
            if (c != '\\') {
                b.append(c);
                continue;
            }
            char e = s.charAt(i[0]++);
            switch (e) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'b' -> b.append('\b');
                case 'f' -> b.append('\f');
                case 'u' -> {
                    b.append((char) Integer.parseInt(s.substring(i[0], i[0] + 4), 16));
                    i[0] += 4;
                }
                default -> b.append(e);
            }
        }
    }

    public static String escape(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : (s == null ? "" : s).toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.toString();
    }
}

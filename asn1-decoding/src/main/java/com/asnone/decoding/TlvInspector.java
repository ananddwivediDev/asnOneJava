package com.asnone.decoding;

import com.asnone.core.ber.BerPrimitives;
import com.asnone.core.tag.TagClass;
import com.asnone.core.tree.DecodeResult;
import com.asnone.core.tree.DecodedNode;
import com.asnone.core.tree.NodeStatus;
import com.asnone.core.type.TypeKind;
import com.asnone.core.value.BitString;
import com.asnone.core.value.CharacterSets;
import com.asnone.core.value.Hex;
import com.asnone.diagnostics.DiagnosticCollector;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reverse-engineering mode: shows the TLV structure of BER/DER/CER data <b>without a specification</b>.
 * <p>
 * UNIVERSAL types are interpreted (INTEGER, BOOLEAN, OID, strings, times...). OCTET STRING and
 * BIT STRING contents that are themselves valid TLV data (common in X.509, CMS, SNMP) are shown
 * as encapsulated children. Context/application/private primitives are shown as hex with an
 * ASCII preview when printable.
 */
public final class TlvInspector {

    private TlvInspector() {
    }

    public static DecodeResult inspect(byte[] data) {
        DiagnosticCollector d = new DiagnosticCollector();
        TlvReader reader = new TlvReader(data, false, x -> { });
        DecodedNode root = new DecodedNode("input", "$", "TLV stream", "");
        root.span(0, 0, data.length, data.length);
        long pos = 0;
        int i = 0;
        try {
            while (pos < data.length) {
                DecodedNode n = node(reader, pos, data.length, "$[" + i + "]", 0);
                root.addChild(n);
                pos = n.offset() + n.totalLength();
                i++;
            }
        } catch (TlvReader.TlvException e) {
            d.report(e.diagnostic());
            root.addDiagnostic(e.diagnostic());
        }
        DecodedNode result = root.children().size() == 1 && d.isEmpty() ? root.children().get(0) : root;
        return new DecodeResult(null, result, d, List.of(), pos);
    }

    private static DecodedNode node(TlvReader r, long pos, long limit, String path, int depth) {
        TlvHeader h = r.readHeader(pos, limit, path);
        long end = r.endOf(h, limit, path, 0);
        boolean universal = h.tag().tagClass() == TagClass.UNIVERSAL;
        TypeKind k = universal ? TypeKind.fromUniversalTag(h.tag().number()) : null;
        String kind = k != null ? (h.constructed() && k == TypeKind.SEQUENCE ? "SEQUENCE" : k.asn1Name())
                : h.tag().toString();
        DecodedNode n = new DecodedNode(kind, path, kind, k == null ? "" : k.asn1Name());
        n.tag(h.tag(), h.constructed()).span(h.offset(), h.headerLength(), h.length(), end - h.offset());

        if (h.constructed()) {
            long p = h.contentStart();
            long cend = h.indefinite() ? end - 2 : h.contentEnd();
            int i = 0;
            while (p < cend) {
                DecodedNode c = node(r, p, cend, path + "[" + i + "]", depth + 1);
                n.addChild(c);
                p = c.offset() + c.totalLength();
                i++;
            }
            return n;
        }

        byte[] c = Arrays.copyOfRange(r.data(), (int) h.contentStart(), (int) h.contentEnd());
        try {
            n.value(interpret(k, c));
        } catch (RuntimeException e) {
            n.value("(" + e.getMessage() + ") " + Hex.encode(c)).status(NodeStatus.WARNING);
        }
        // encapsulated TLV (OCTET STRING / BIT STRING / unknown primitive containing valid BER)
        if (depth < 32 && (k == null || k == TypeKind.OCTET_STRING || k == TypeKind.BIT_STRING)) {
            int skip = k == TypeKind.BIT_STRING ? 1 : 0;
            if (c.length > skip + 1 && (k != TypeKind.BIT_STRING || c[0] == 0)) {
                List<DecodedNode> inner = tryParse(r, h.contentStart() + skip, h.contentEnd(), path, depth);
                if (inner != null) for (DecodedNode x : inner) n.addChild(x);
            }
        }
        return n;
    }

    private static List<DecodedNode> tryParse(TlvReader r, long start, long end, String path, int depth) {
        List<DecodedNode> out = new ArrayList<>();
        try {
            long p = start;
            int i = 0;
            while (p < end) {
                DecodedNode c = node(r, p, end, path + "{" + i + "}", depth + 1);
                if (c.tag().tagClass() == TagClass.UNIVERSAL && c.tag().number() == 0) return null; // EOC / zero bytes: not TLV
                out.add(c);
                p = c.offset() + c.totalLength();
                i++;
            }
            return p == end && !out.isEmpty() ? out : null;
        } catch (TlvReader.TlvException e) {
            return null;
        }
    }

    private static Object interpret(TypeKind k, byte[] c) {
        if (k == null) {
            boolean printable = c.length > 0;
            for (byte b : c) if (b < 0x20 || b > 0x7E) printable = false;
            return printable ? "'" + Hex.encode(c) + "'H \"" + new String(c, StandardCharsets.US_ASCII) + "\"" : c;
        }
        return switch (k) {
            case BOOLEAN -> c.length == 1 ? c[0] != 0 : "invalid BOOLEAN length " + c.length;
            case INTEGER, ENUMERATED -> c.length == 0 ? "empty" : new BigInteger(c);
            case NULL -> "NULL";
            case OBJECT_IDENTIFIER -> BerPrimitives.decodeOid(c, 0, c.length, false);
            case RELATIVE_OID -> BerPrimitives.decodeOid(c, 0, c.length, true);
            case REAL -> BerPrimitives.decodeReal(c, 0, c.length).value();
            case BIT_STRING -> c.length == 0 ? "invalid (no unused-bits octet)"
                    : new BitString(Arrays.copyOfRange(c, 1, c.length), (c.length - 1) * 8 - (c[0] & 7));
            case OCTET_STRING -> c;
            default -> k.isCharacterString() ? new String(c, CharacterSets.charset(k)) : c;
        };
    }
}

package com.khatechlabs.payeematch.security.eidas;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A minimal reader of ASN.1 DER, enough to walk a certificate's subject name and its qualified
 * certificate statements without a cryptography library. Malformed input throws {@link
 * IllegalArgumentException}.
 *
 * @author Navjyot Joshi
 */
final class Der {

  static final int SEQUENCE = 0x30;
  static final int SET = 0x31;
  static final int OCTET_STRING = 0x04;
  static final int OID = 0x06;

  /** One element: its tag and the bytes of its content. */
  static final class Element {
    private final int tag;
    private final byte[] data;
    private final int start;
    private final int end;

    Element(int tag, byte[] data, int start, int end) {
      this.tag = tag;
      this.data = data;
      this.start = start;
      this.end = end;
    }

    /** The elements inside a constructed element (SEQUENCE, SET). */
    List<Element> children() {
      List<Element> out = new ArrayList<>();
      int pos = start;
      while (pos < end) {
        Element e = read(data, pos, end);
        out.add(e);
        pos = e.next();
      }
      return out;
    }

    int next() {
      return end;
    }

    int tag() {
      return tag;
    }

    /** The content of a primitive element as a dotted object identifier. */
    String oid() {
      expect(OID);
      if (start == end) {
        throw new IllegalArgumentException("Empty OID");
      }
      StringBuilder sb = new StringBuilder();
      long value = 0;
      boolean first = true;
      for (int i = start; i < end; i++) {
        int b = data[i] & 0xFF;
        value = (value << 7) | (b & 0x7F);
        if (value > Integer.MAX_VALUE) {
          throw new IllegalArgumentException("OID arc too large");
        }
        if ((b & 0x80) == 0) {
          if (first) {
            int top = value < 40 ? 0 : value < 80 ? 1 : 2;
            sb.append(top).append('.').append(value - 40L * top);
            first = false;
          } else {
            sb.append('.').append(value);
          }
          value = 0;
        }
      }
      return sb.toString();
    }

    /** The content of a string element, or null if the tag is not a string type. */
    String string() {
      return switch (tag) {
        case 0x0C, 0x13, 0x16, 0x14 -> // UTF8String, PrintableString, IA5String, TeletexString
            new String(data, start, end - start, StandardCharsets.UTF_8);
        case 0x1E -> new String(data, start, end - start, StandardCharsets.UTF_16BE); // BMPString
        default -> null;
      };
    }

    /** The element held in an OCTET STRING. */
    Element unwrap() {
      expect(OCTET_STRING);
      Element inner = read(data, start, end);
      if (inner.next() != end) {
        throw new IllegalArgumentException("Trailing bytes");
      }
      return inner;
    }

    void expect(int expected) {
      if (tag != expected) {
        throw new IllegalArgumentException("Unexpected DER tag " + tag);
      }
    }
  }

  private Der() {}

  /** Reads one element that fills {@code der} exactly. */
  static Element parse(byte[] der) {
    Element e = read(der, 0, der.length);
    if (e.next() != der.length) {
      throw new IllegalArgumentException("Trailing bytes");
    }
    return e;
  }

  private static Element read(byte[] data, int pos, int limit) {
    if (pos + 2 > limit) {
      throw new IllegalArgumentException("Truncated DER");
    }
    int tag = data[pos] & 0xFF;
    if ((tag & 0x1F) == 0x1F) {
      throw new IllegalArgumentException("Multi-byte tags are not supported");
    }
    int lengthByte = data[pos + 1] & 0xFF;
    int p = pos + 2;
    int length;
    if (lengthByte < 0x80) {
      length = lengthByte;
    } else {
      int count = lengthByte & 0x7F;
      if (count == 0 || count > 3 || p + count > limit) {
        throw new IllegalArgumentException("Unsupported DER length");
      }
      length = 0;
      for (int i = 0; i < count; i++) {
        length = (length << 8) | (data[p++] & 0xFF);
      }
    }
    if (length > limit - p) {
      throw new IllegalArgumentException("Truncated DER");
    }
    return new Element(tag, data, p, p + length);
  }
}

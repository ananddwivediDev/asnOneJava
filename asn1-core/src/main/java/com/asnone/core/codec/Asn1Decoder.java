package com.asnone.core.codec;

import com.asnone.core.tree.DecodeResult;
import com.asnone.core.type.Asn1Type;

/** Decodes input of one encoding rule into values of a compiled type. Implementations must be stateless and thread-safe. */
public interface Asn1Decoder {

    DecodeResult decode(Asn1Type type, byte[] input, DecodeOptions options);
}

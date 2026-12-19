package com.asnone.core.codec;

import java.util.Set;

/**
 * Plugin SPI for encoding rules. Implementations are discovered with {@link java.util.ServiceLoader}
 * (file {@code META-INF/services/com.asnone.core.codec.CodecProvider}) or registered manually
 * with {@link CodecRegistry#register(CodecProvider)}.
 */
public interface CodecProvider {

    /** Rules this provider implements. */
    Set<EncodingRule> rules();

    Asn1Encoder encoder(EncodingRule rule);

    Asn1Decoder decoder(EncodingRule rule);
}

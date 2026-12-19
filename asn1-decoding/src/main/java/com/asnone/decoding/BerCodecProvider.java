package com.asnone.decoding;

import com.asnone.core.codec.Asn1Decoder;
import com.asnone.core.codec.Asn1Encoder;
import com.asnone.core.codec.CodecProvider;
import com.asnone.core.codec.EncodingRule;
import com.asnone.encoding.BerEncoder;

import java.util.Set;

/**
 * Registers BER, DER and CER with the {@link com.asnone.core.codec.CodecRegistry}
 * (discovered through {@code META-INF/services}).
 */
public final class BerCodecProvider implements CodecProvider {

    @Override
    public Set<EncodingRule> rules() {
        return Set.of(EncodingRule.BER, EncodingRule.DER, EncodingRule.CER);
    }

    @Override
    public Asn1Encoder encoder(EncodingRule rule) {
        return new BerEncoder(rule);
    }

    @Override
    public Asn1Decoder decoder(EncodingRule rule) {
        return new BerDecoder(rule);
    }
}

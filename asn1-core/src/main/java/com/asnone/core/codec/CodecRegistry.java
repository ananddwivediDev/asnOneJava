package com.asnone.core.codec;

import java.util.EnumMap;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;

/** Looks up encoders and decoders by rule. Thread-safe. */
public final class CodecRegistry {

    private final Map<EncodingRule, CodecProvider> providers = new EnumMap<>(EncodingRule.class);

    /** Registry pre-filled with every provider found on the class path via ServiceLoader. */
    public static CodecRegistry discover() {
        CodecRegistry r = new CodecRegistry();
        for (CodecProvider p : ServiceLoader.load(CodecProvider.class)) r.register(p);
        return r;
    }

    public synchronized CodecRegistry register(CodecProvider provider) {
        for (EncodingRule rule : provider.rules()) providers.put(rule, provider);
        return this;
    }

    public synchronized boolean supports(EncodingRule rule) {
        return providers.containsKey(rule);
    }

    public synchronized Set<EncodingRule> supportedRules() {
        return Set.copyOf(providers.keySet());
    }

    public synchronized Asn1Encoder encoder(EncodingRule rule) {
        return require(rule).encoder(rule);
    }

    public synchronized Asn1Decoder decoder(EncodingRule rule) {
        return require(rule).decoder(rule);
    }

    private CodecProvider require(EncodingRule rule) {
        CodecProvider p = providers.get(rule);
        if (p == null) {
            throw new UnsupportedOperationException("Encoding rule " + rule + " (" + rule.description()
                    + ") is not implemented yet. Supported rules: " + providers.keySet());
        }
        return p;
    }
}

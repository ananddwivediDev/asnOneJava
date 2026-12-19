# Samples

| File | What |
|---|---|
| `user-message.asn` | Example module: IMPLICIT TAGS, APPLICATION tag, OPTIONAL/DEFAULT, nested SEQUENCE, SEQUENCE OF with SIZE, named BIT STRING, CHOICE, ENUMERATED with extension, FROM constraint, value references |
| `user-message.json` | A valid `UserMessage` value in JSON |
| `user-message.der` / `.hex` | That value encoded with DER (binary / hex text) |
| `pkix-subset.asn` | RFC 5280 subset to decode X.509 certificates |
| `ec-selfsigned.cer` | Self-signed EC certificate created with OpenSSL (DER) |

Try:
```
asn1 decode samples/user-message.asn --type UserMessage --in samples/user-message.der
asn1 decode samples/user-message.asn --type UserMessage --in samples/user-message.hex --json
asn1 decode samples/pkix-subset.asn --type Certificate --in samples/ec-selfsigned.cer
asn1 inspect --in samples/ec-selfsigned.cer
```

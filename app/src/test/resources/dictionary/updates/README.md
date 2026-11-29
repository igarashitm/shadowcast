# Dictionary update fixtures

`manifest.json` is a made-up dictpack manifest, signed with a throwaway ECDSA P-256 test key
(`openssl dgst -sha256 -sign`) into `manifest.json.sig`. `test-public-key.b64` is that key's
public half (X.509 SubjectPublicKeyInfo, DER, Base64), the form the app embeds. The private test
key isn't kept; it signs nothing else.

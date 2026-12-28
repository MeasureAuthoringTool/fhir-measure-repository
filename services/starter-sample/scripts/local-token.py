#!/usr/bin/env python3
"""Mint a short-lived synthetic principal token for the local-only verifier."""

import base64
import hashlib
import hmac
import json
import os
import time


def encode(value):
    return base64.urlsafe_b64encode(
        json.dumps(value, separators=(",", ":")).encode()
    ).rstrip(b"=")


def main():
    secret = os.environ.get("FMR_SERVICE_LOCAL_JWT_SECRET", "").encode()
    if len(secret) < 32:
        raise SystemExit("Set FMR_SERVICE_LOCAL_JWT_SECRET to at least 32 UTF-8 bytes")
    now = int(time.time())
    header = encode({"alg": "HS256", "typ": "JWT"})
    claims = encode({
        "iss": "fmr-local",
        "aud": "fmr-services",
        "sub": "synthetic-developer",
        "iat": now,
        "exp": now + 300,
    })
    message = header + b"." + claims
    signature = base64.urlsafe_b64encode(
        hmac.new(secret, message, hashlib.sha256).digest()
    ).rstrip(b"=")
    print((message + b"." + signature).decode())


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Segel nilai rahasia (URL server / APP_KEY) supaya hanya bisa dibuka oleh APK yang ditandatangani kunci rilis kamu.

Pakai:
  1) Ambil SHA-256 sertifikat rilis:
       keytool -list -v -keystore /path/release.keystore -alias ALIAS | grep "SHA256:"
  2) python3 tools/seal.py --cert AB:CD:... --value "https://api.domainkamu.com"
  3) Tempel hasilnya ke Config.S_URL. Ulangi untuk APP_KEY -> Config.S_KEY
     (APP_KEY: node -e "console.log(require('crypto').randomBytes(32).toString('hex'))", isi yang sama di env server).
Kalau ganti keystore, semua blob harus disegel ulang.
"""
import argparse, base64, hashlib, os, re, sys
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

ap = argparse.ArgumentParser()
ap.add_argument('--cert', required=True, help='SHA-256 sertifikat (hex, boleh pakai titik dua)')
ap.add_argument('--value', required=True)
a = ap.parse_args()

hexs = re.sub(r'[^0-9a-fA-F]', '', a.cert)
if len(hexs) != 64:
    sys.exit('fingerprint harus SHA-256 (64 hex)')
key = hashlib.sha256(b'udun|' + bytes.fromhex(hexs)).digest()
iv = os.urandom(12)
blob = iv + AESGCM(key).encrypt(iv, a.value.encode(), None)
print(base64.b64encode(blob).decode())

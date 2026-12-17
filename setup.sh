#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
ip=$(tailscale ip -4)
python3 -c 'import ipaddress,sys; assert ipaddress.ip_address(sys.argv[1]) in ipaddress.ip_network("100.64.0.0/10")' "$ip"
if [[ ! -e server.key && ! -e server.crt ]]; then
 openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes \
  -keyout server.key -out server.crt -days 3650 -subj /CN=LiveCaptions -addext "subjectAltName=IP:$ip"
fi
openssl x509 -in server.crt -noout -checkip "$ip" | grep -F 'does match'
uv venv --allow-existing -p 3.12 .venv
uv pip install --python .venv/bin/python -r requirements.txt
mkdir -p small
tmp=$(mktemp -d)
trap 'rm -r "$tmp"' EXIT
for name in config.json model.bin tokenizer.json vocabulary.txt; do
 if [[ ! -s small/$name ]]; then
  curl --retry 3 -fsSL "https://huggingface.co/Systran/faster-whisper-small/resolve/main/$name" -o "$tmp/$name"
  mv "$tmp/$name" small/
 fi
done
for pair in en_vi-1_9 vi_en-1_9 en_zh-1_9 zh_en-1_9 en_ja-1_1 ja_en-1_1; do
 dir=translate-$pair
 if [[ $pair == *ja* ]]; then dir=${pair%-*}; fi
 if [[ ! -s $dir/model/model.bin || ! -s $dir/sentencepiece.model ]]; then
  curl --retry 3 -fsSL "https://argos-net.com/v1/translate-$pair.argosmodel" -o "$tmp/package.zip"
  unzip -oq "$tmp/package.zip" "$dir/model/*" "$dir/sentencepiece.model"
 fi
done
echo "Run .venv/bin/python api.py and download http://$ip:8766/server.json on Android."

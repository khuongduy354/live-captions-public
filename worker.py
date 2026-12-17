import json
import select
import sys

from engine import caption

while select.select([sys.stdin], [], [], 300)[0]:
    header = sys.stdin.buffer.readline()
    if not header:
        break
    src, dst, n, context = json.loads(header)
    data = sys.stdin.buffer.read(n)
    print(json.dumps(caption(data, src, dst, context)), flush=True)
    del data

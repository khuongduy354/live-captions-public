import asyncio
import ipaddress
import json
import subprocess
import sys
from pathlib import Path

from aiohttp import web

BASE = Path(__file__).resolve().parent
languages = dict(en="en", vi="vi", ja="ja", zh="zh")
worker = None


async def process(data, src, dst, context):
    global worker
    if worker is None or worker.returncode is not None:
        worker = await asyncio.create_subprocess_exec(
            sys.executable, str(BASE / "worker.py"), stdin=-1, stdout=-1
        )
    try:
        worker.stdin.write(
            (json.dumps([src, dst, len(data), context]) + "\n").encode() + data
        )
        await worker.stdin.drain()
        line = await asyncio.wait_for(worker.stdout.readline(), 30)
        return json.loads(line)
    except BaseException:
        if worker.returncode is None:
            worker.kill()
        await worker.wait()
        worker = None
        raise


tailnet = ipaddress.ip_network("100.64.0.0/10")

ip = subprocess.check_output(["tailscale", "ip", "-4"], text=True).strip()
if ipaddress.ip_address(ip) not in tailnet:
    raise ValueError("Expected a Tailscale IPv4 address")


@web.middleware
async def tailnet_only(request, handler):
    if not request.remote or ipaddress.ip_address(request.remote) not in tailnet:
        raise web.HTTPForbidden()
    return await handler(request)


busy = asyncio.Lock()


async def transcribe(req):
    src = req.query.get("src", "en")
    dst = req.query.get("dst", "vi")
    if src not in [*languages.values(), "auto"] or dst not in [
        *languages.values(),
        "off",
    ]:
        raise web.HTTPBadRequest()
    if req.content_type != "application/octet-stream":
        raise web.HTTPUnsupportedMediaType()
    async with asyncio.timeout(8):
        data = await req.read()
    if not data or len(data) % 2:
        raise web.HTTPBadRequest()
    try:
        context = int(req.query.get("context", "0"))
    except ValueError:
        raise web.HTTPBadRequest()
    if not 0 <= context < len(data) or context % 2 or (context and src != "auto"):
        raise web.HTTPBadRequest()
    if busy.locked():
        raise web.HTTPTooManyRequests()
    async with busy:
        result = await process(data, src, dst, context)
    return web.json_response(result, headers={"Cache-Control": "no-store"})


async def config(req):
    return web.json_response(
        {"host": ip, "certificate": (BASE / "server.crt").read_text()},
        headers={
            "Content-Disposition": "attachment; filename=live-captions.json",
            "Cache-Control": "no-store",
        },
    )


async def apk(req):
    return web.FileResponse(
        BASE / "LiveCaptions.apk",
        headers={
            "Content-Type": "application/vnd.android.package-archive",
            "Content-Disposition": 'attachment; filename="LiveCaptions.apk"',
        },
    )


app = web.Application(middlewares=[tailnet_only], client_max_size=256001)
app.add_routes([web.post("/v1/caption", transcribe)])


async def serve():
    import ssl

    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(BASE / "server.crt", BASE / "server.key")
    downloads = web.Application(middlewares=[tailnet_only])
    downloads.add_routes([web.get("/server.json", config)])
    if (BASE / "LiveCaptions.apk").is_file():
        downloads.add_routes([web.get("/app.apk", apk)])
    for service, port, tls in [(downloads, 8766, None), (app, 8765, ctx)]:
        runner = web.AppRunner(service, access_log=None)
        await runner.setup()
        await web.TCPSite(runner, ip, port, ssl_context=tls).start()
    print("Ready", flush=True)
    await asyncio.Event().wait()


asyncio.run(serve())

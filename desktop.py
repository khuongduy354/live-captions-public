import json
import queue
import ssl
import subprocess as sp
import sys
import threading
import time
import tkinter as tk
import urllib.request
from pathlib import Path
from tkinter import ttk

BASE = Path(__file__).resolve().parent
langs = {
    "English": "en",
    "Tiếng Việt": "vi",
    "日本語": "ja",
    "中文": "zh",
    "Captions only": "off",
}
host = sp.check_output(["tailscale", "ip", "-4"], text=True).strip()



def submit(pcm, src, dst):
    req = urllib.request.Request(
        f"https://{host}:8765/v1/caption?src={src}&dst={dst}",
        data=pcm,
        headers={"Content-Type": "application/octet-stream"},
    )
    context = ssl.create_default_context(cafile=str(BASE / "server.crt"))
    client = urllib.request.build_opener(
        urllib.request.ProxyHandler({}), urllib.request.HTTPSHandler(context=context)
    )
    with client.open(req, timeout=25) as r:
        return json.load(r)


def capture(q, proc):
    import numpy as np

    data = bytearray()
    silence = 0
    while frame := proc.stdout.read(3200):
        silence = (
            silence + 1
            if np.max(np.abs(np.frombuffer(frame, dtype="<i2").astype("int32"))) < 175
            else 0
        )
        if silence and not data:
            continue
        data.extend(frame)
        if len(data) >= 96000 or (silence >= 3 and len(data) >= 32000):
            try:
                q.put_nowait(bytes(data))
            except queue.Full:
                pass
            data.clear()
    q.put(None)


def start_capture():
    return sp.Popen(
        [
            "parec",
            "--latency-msec=100",
            "--device=@DEFAULT_MONITOR@",
            "--channels=1",
            "--rate=16000",
            "--format=s16le",
            "--raw",
        ],
        stdout=sp.PIPE,
    )


def launch():
    root = tk.Tk()
    root.title("Live Captions")
    root.overrideredirect(True)
    root.attributes("-topmost", True)
    bg = "#121d2b"
    root.configure(bg=bg, padx=18, pady=14)

    def position(w, h):
        root.geometry(
            f"{w}x{h}+{(root.winfo_screenwidth() - w) // 2}+{root.winfo_screenheight() - h - 65}"
        )

    position(640, 222)

    def drag(e):
        root.geometry(f"+{e.x_root - root.dx}+{e.y_root - root.dy}")

    def mark(e):
        root.dx = e.x_root - root.winfo_x()
        root.dy = e.y_root - root.winfo_y()

    def label(s, size, color="white"):
        l = tk.Label(
            root, text=s, font=("Noto Sans", size), fg=color, bg=bg, wraplength=920
        )
        l.pack(pady=3)
        l.bind("<Button-1>", mark)
        l.bind("<B1-Motion>", drag)
        return l

    label("Live Captions", 16)
    label("Enter this Tailscale IP on Android", 11, "#8ce4d5")
    server = tk.Frame(root, bg=bg)
    server.pack(pady=5)
    tk.Label(server, text=host, font=("Noto Sans", 17), fg="white", bg=bg).pack(side="left")

    def copy_ip():
        root.clipboard_clear()
        root.clipboard_append(host)
        copy.config(text="Copied")
        copy.after(1600, lambda: copy.config(text="Copy IP"))

    copy = ttk.Button(server, text="Copy IP", command=copy_ip)
    copy.pack(side="left", padx=12)
    row = tk.Frame(root, bg=bg)
    row.pack(pady=10)

    def box(names, index):
        b = ttk.Combobox(row, values=names, state="readonly", width=14)
        b.current(index)
        b.pack(side="left", padx=4)
        return b

    a = box(list(langs)[:-1], 0)
    b = box(list(langs), 1)

    def begin():
        src, dst = langs[a.get()], langs[b.get()]
        for widget in root.winfo_children():
            widget.destroy()
        position(960, 172)
        proc = start_capture()

        def close(*_):
            proc.terminate()
            root.destroy()

        root.bind("<Escape>", close)
        ttk.Button(root, text="Stop", command=close).pack(side="right")
        msg = label("Listening to desktop audio  ·  Drag to move", 14)
        trans = label("", 15, "#8ce4d5")
        chunks = queue.Queue(2)
        results = queue.Queue()

        def worker():
            while (data := chunks.get()) is not None:
                try:
                    results.put(submit(data, src, dst))
                except Exception:
                    results.put(
                        dict(text="Caption service busy or offline", translation="")
                    )
            results.put(dict(text="Audio source closed", translation=""))

        last = time.monotonic()

        def poll():
            nonlocal last
            while not results.empty():
                result = results.get()
                if result["text"]:
                    msg.config(text=result["text"])
                    trans.config(text=result["translation"])
                    last = time.monotonic()
            if time.monotonic() - last > 8:
                msg.config(text="Listening…")
                trans.config(text="")
            root.after(100, poll)

        threading.Thread(target=capture, args=(chunks, proc), daemon=True).start()
        threading.Thread(target=worker, daemon=True).start()
        poll()

    ttk.Button(row, text="Start desktop", command=begin).pack(side="left", padx=6)
    ttk.Button(row, text="Close", command=root.destroy).pack(side="left")
    root.bind("<Escape>", lambda e: root.destroy())
    if "--test" in sys.argv:
        root.after(300, root.destroy)
    root.mainloop()


if __name__ == "__main__":
    launch()

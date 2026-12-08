#!/usr/bin/env python3
"""Menggambar konten uji ke root window sebuah X server (mis. Xvnc) untuk tes integrasi RIFT.

  xvnc-draw.py :77 init     gambar awal: area solid, garis dua warna, 16 warna, gradien, derau
  xvnc-draw.py :77 update   perubahan: area derau baru, isi ulang, dan copy_area (memicu CopyRect)

Bergantung pada python-xlib (pip install python-xlib). Visual TrueColor 24-bit: piksel = 0xRRGGBB.
"""
import random
import sys

from Xlib import X, display

SOLID_RGB = 0x336699
SOLID_RECT = (20, 20, 100, 50)  # x, y, w, h


def main() -> None:
    disp = display.Display(sys.argv[1])
    mode = sys.argv[2]
    root = disp.screen().root
    gc = root.create_gc(foreground=0, background=0)

    def fill(x, y, w, h, rgb):
        gc.change(foreground=rgb)
        root.fill_rectangle(gc, x, y, w, h)

    def noise(x, y, w, h, seed):
        rnd = random.Random(seed)
        for band in range(0, h, 40):  # pita kecil agar permintaan X tetap kecil
            rows = min(40, h - band)
            data = bytes(rnd.randrange(256) for _ in range(w * rows * 4))
            root.put_image(gc, x, y + band, w, rows, X.ZPixmap, 24, 0, data)

    if mode == "init":
        fill(*SOLID_RECT, SOLID_RGB)
        for i in range(6):  # garis dua warna (palet 2)
            fill(20, 300 + i * 8, 300, 8, 0xFFFFFF if i % 2 == 0 else 0x000080)
        for i in range(16):  # 16 warna berbeda (palet 16)
            fill(20 + i * 16, 400, 16, 16, 0x0A0B0C + i * 0x101010)
        for i in range(256):  # gradien (banyak warna)
            fill(350 + i, 20, 1, 40, (i << 16) | (128 << 8) | (255 - i))
        noise(200, 100, 240, 200, seed=1)  # derau: memaksa ubin mentah
    elif mode == "update":
        noise(60, 150, 100, 100, seed=2)
        fill(300, 420, 80, 40, 0xFF8800)
        # copy_area dari area solid: server mengirim CopyRect (atau menggambar ulang)
        root.copy_area(gc, root, SOLID_RECT[0], SOLID_RECT[1], SOLID_RECT[2], SOLID_RECT[3], 500, 420)
    else:
        raise SystemExit("mode harus init atau update")
    disp.sync()


if __name__ == "__main__":
    main()

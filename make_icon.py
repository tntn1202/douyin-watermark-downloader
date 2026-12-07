#!/usr/bin/env python3
"""生成「视频下载」启动图标：深绿 #2e5e3a 底 + 白色播放三角 + 白色托盘横杠。
- 旧式图标：圆角方底 + 图形（各密度 PNG），另出圆形版作 roundIcon。
- 自适应图标前景：透明底、只有图形，图形落在中央安全区内。
全部先在 4 倍画布上画，再用 LANCZOS 缩小，保证边缘平滑、小尺寸清晰。
"""
from PIL import Image, ImageDraw
import os

GREEN = (46, 94, 58, 255)      # #2e5e3a
WHITE = (255, 255, 255, 255)
SS = 4                          # 超采样倍数


def draw_glyph(d, s, big=False):
    """在 s×s 画布上画白色「播放三角 + 托盘横杠」。big=True 时图形放大（自适应前景用）。"""
    if big:
        tri = [(0.352 * s, 0.225 * s), (0.352 * s, 0.590 * s), (0.700 * s, 0.407 * s)]
        bar = [0.315 * s, 0.660 * s, 0.720 * s, 0.725 * s]
    else:
        tri = [(0.385 * s, 0.275 * s), (0.385 * s, 0.585 * s), (0.685 * s, 0.430 * s)]
        bar = [0.355 * s, 0.650 * s, 0.685 * s, 0.705 * s]
    d.polygon(tri, fill=WHITE)
    r = (bar[3] - bar[1]) / 2
    d.rounded_rectangle(bar, radius=r, fill=WHITE)


def master_legacy():
    s = 768 * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([0, 0, s - 1, s - 1], radius=0.22 * s, fill=GREEN)
    draw_glyph(d, s)
    return img.resize((768, 768), Image.LANCZOS)


def master_round():
    s = 768 * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.ellipse([0, 0, s - 1, s - 1], fill=GREEN)
    draw_glyph(d, s)
    return img.resize((768, 768), Image.LANCZOS)


def master_foreground():
    s = 768 * SS
    img = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    draw_glyph(d, s, big=True)
    return img.resize((768, 768), Image.LANCZOS)


def main():
    root = os.path.expanduser("~/workspace/tools/douyin-apk/src/res")
    legacy = master_legacy()
    round_ = master_round()
    fg = master_foreground()
    densities = {  # 目录: (旧式图标边长, 自适应前景边长=108dp)
        "mipmap-mdpi": (48, 108),
        "mipmap-hdpi": (72, 162),
        "mipmap-xhdpi": (96, 216),
        "mipmap-xxhdpi": (144, 324),
        "mipmap-xxxhdpi": (192, 432),
    }
    for dirname, (icon_px, fg_px) in densities.items():
        dpath = os.path.join(root, dirname)
        os.makedirs(dpath, exist_ok=True)
        legacy.resize((icon_px, icon_px), Image.LANCZOS).save(
            os.path.join(dpath, "ic_launcher.png"))
        round_.resize((icon_px, icon_px), Image.LANCZOS).save(
            os.path.join(dpath, "ic_launcher_round.png"))
        fg.resize((fg_px, fg_px), Image.LANCZOS).save(
            os.path.join(dpath, "ic_launcher_foreground.png"))
        print(dirname, "ok")
    os.makedirs(os.path.join(root, "mipmap-anydpi-v26"), exist_ok=True)
    os.makedirs(os.path.join(root, "values"), exist_ok=True)
    print("done")


if __name__ == "__main__":
    main()

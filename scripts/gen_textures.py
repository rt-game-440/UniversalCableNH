import os
import struct
import zlib


def write_png(path: str, width: int, height: int, pixels: list[tuple[int, int, int, int]]) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    raw = bytearray()
    for y in range(height):
        raw.append(0)  # filter type 0
        for x in range(width):
            r, g, b, a = pixels[y * width + x]
            raw.extend((r, g, b, a))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), 9)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def gen_cable_textures(folder: str) -> None:
    # GT 按方块坐标裁切 UV，玻璃占中央 16 像素，芯占 8 像素。沿轴不画横缝。
    def pixel(x: int, y: int, shape: str, glass: bool):
        u, v = abs(x - 31.5), abs(y - 31.5)
        d = {"h": v, "v": u, "end": max(u, v), "join": 0}[shape]
        if not glass:
            shade = 183 if d >= 3 else 227 if d >= 2 else 255
            return shade, shade, shade, 255
        if d >= 7:
            return 239, 252, 255, 211
        if d >= 6:
            return 129, 191, 215, 114
        if d >= 5 and (y if shape == "h" else x) < 32:
            return 255, 255, 255, 144
        return 203, 237, 248, 70

    for layer in ("core", "glass"):
        for shape in ("h", "v", "end", "join"):
            px = [pixel(x, y, shape, layer == "glass") for y in range(64) for x in range(64)]
            write_png(f"{folder}/cable_{layer}_{shape}.png", 64, 64, px)


def gen_transceiver_texture(path: str) -> None:
    # 16x16 无线万用收发器纹理（中心发光量子核 + 金属边框）
    px = []
    for y in range(16):
        for x in range(16):
            dx = abs(x - 7.5)
            dy = abs(y - 7.5)
            dist = max(dx, dy)
            if dist >= 7.0:
                px.append((70, 76, 88, 255))
            elif dist >= 5.5:
                px.append((140, 148, 162, 255))
            elif dist <= 2.0:
                px.append((255, 255, 255, 255))
            elif dist <= 3.5:
                px.append((210, 235, 255, 255))
            elif x in (7, 8) or y in (7, 8):
                px.append((190, 215, 240, 255))
            else:
                px.append((105, 114, 130, 255))
    write_png(path, 16, 16, px)


def gen_linker_texture(path: str) -> None:
    # 16x16 无线绑定器物品纹理（带透明背景的科技手持器）
    px = []
    for y in range(16):
        for x in range(16):
            if 5 <= x <= 10 and 4 <= y <= 13:
                if x in (5, 10) or y in (4, 13):
                    px.append((60, 68, 82, 255))
                elif 6 <= x <= 9 and 5 <= y <= 8:
                    px.append((90, 220, 255, 255))
                elif x == 7 and y == 10:
                    px.append((255, 90, 110, 255))
                elif x == 8 and y == 10:
                    px.append((80, 255, 140, 255))
                else:
                    px.append((130, 140, 158, 255))
            elif x == 8 and 1 <= y <= 3:
                px.append((210, 240, 255, 255))
            elif y == 1 and x in (7, 9):
                px.append((120, 225, 255, 255))
            else:
                px.append((0, 0, 0, 0))
    write_png(path, 16, 16, px)


def gen_upgrader_texture(path: str) -> None:
    # 16x16 万用升级工具纹理（深金属手柄 + 发光青蓝向上升级箭头与能量环）
    px = [(0, 0, 0, 0)] * (16 * 16)

    def put(x: int, y: int, rgba: tuple[int, int, int, int]) -> None:
        if 0 <= x < 16 and 0 <= y < 16:
            px[y * 16 + x] = rgba

    dark = (48, 56, 70, 255)
    mid = (118, 130, 150, 255)
    light = (182, 196, 214, 255)
    cyan_glow = (72, 232, 255, 255)
    cyan_core = (210, 250, 255, 255)
    gold = (255, 196, 68, 255)

    # 斜向科技手柄（左下到中段）
    for i in range(7):
        x = 2 + i
        y = 13 - i
        put(x, y, mid)
        put(x + 1, y, dark)
        put(x, y - 1, light)
    put(2, 13, dark)
    put(3, 14, dark)
    put(1, 12, dark)

    # 顶部升级能量头（右上六角框 + 向上升级箭头）
    for y in range(2, 10):
        for x in range(6, 14):
            dx = abs(x - 9.5)
            dy = abs(y - 5.5)
            if max(dx, dy) == 3.5 and (dx + dy) <= 6.0:
                put(x, y, dark)
            elif max(dx, dy) <= 2.5:
                put(x, y, (34, 48, 66, 255))

    # 亮青色向上箭头
    for x, y in ((9, 3), (10, 3), (8, 4), (9, 4), (10, 4), (11, 4), (9, 5), (10, 5), (9, 6), (10, 6), (9, 7), (10, 7)):
        put(x, y, cyan_glow)
    for x, y in ((9, 4), (10, 4), (9, 5), (10, 5)):
        put(x, y, cyan_core)

    # 金色指示灯节点
    put(6, 9, gold)
    put(7, 8, gold)

    write_png(path, 16, 16, px)


if __name__ == "__main__":
    base = "src/main/resources/assets/gtnhuniversalcable/textures"
    gen_cable_textures(f"{base}/blocks")
    gen_transceiver_texture(f"{base}/blocks/wireless_transceiver.png")
    gen_linker_texture(f"{base}/items/wireless_linker.png")
    gen_upgrader_texture(f"{base}/items/universal_upgrader.png")
    print("Generated cable, transceiver, linker and upgrader textures.")

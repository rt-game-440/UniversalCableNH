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


def gen_cable_texture(path: str) -> None:
    # 16x16 灰度超导万用线缆纹理（搭配运行期电压等级染色）
    px = []
    for y in range(16):
        for x in range(16):
            border = x in (0, 15) or y in (0, 15)
            inner_frame = x in (1, 14) or y in (1, 14)
            ae_stripe = (x + y) % 5 == 0 and 3 <= x <= 12 and 3 <= y <= 12
            if border:
                px.append((130, 135, 145, 255))
            elif inner_frame:
                px.append((175, 182, 195, 255))
            elif ae_stripe:
                px.append((255, 255, 255, 255))
            else:
                shade = 205 + ((x * 7 + y * 13) % 25)
                px.append((shade, shade, min(255, shade + 10), 255))
    write_png(path, 16, 16, px)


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


if __name__ == "__main__":
    base = "src/main/resources/assets/gtnhuniversalcable/textures"
    gen_cable_texture(f"{base}/blocks/universal_cable.png")
    gen_transceiver_texture(f"{base}/blocks/wireless_transceiver.png")
    gen_linker_texture(f"{base}/items/wireless_linker.png")
    print("Generated 3 textures successfully.")

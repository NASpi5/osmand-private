"""What a capture of the emulator's screen shows of the map, in plain Python: the runner may have no imaging
library. The colours are those of mapsand.render.xml and of our own layers; the limits were measured on the
screenshots of v5.5.0-21 to -23."""
import struct
import zlib
from collections import Counter

# The map below the search bar and the chips, above the buttons
MAP = (0, 480, 1080, 1700)
# With a sheet over the lower half
ABOVE_SHEET = (0, 480, 1080, 960)

PIN_RED = (0xEA, 0x43, 0x35)
# The dot of the phone's location: as OsmAnd's OpenGL map draws it, and the middle and the rim of it as OsmAnd's
# plain map and the new engine do. The first two are the dot's middle
LOCATION_BLUES = ((45, 150, 255), (35, 123, 255), (32, 111, 230))
LOCATION_MIDDLES = 2

class Screen:
    """A raw screencap: width, height, format (and colour space), then RGBA."""

    def __init__(self, raw):
        self.width, self.height = struct.unpack_from("<II", raw)
        self.start = len(raw) - self.width * self.height * 4
        if self.start < 12 or not self.width:
            raise ValueError("no screen capture")
        self.raw = raw

    def png(self):
        """The same as a file that can be looked at."""
        row = self.width * 4
        lines = b"".join(b"\0" + self.raw[at:at + row] for at in range(self.start, self.start + self.height * row, row))
        def part(kind, data):
            return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
        return (b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", self.width, self.height, 8, 6, 0, 0, 0))
                + part(b"IDAT", zlib.compress(lines, 1)) + part(b"IEND", b""))

    def sample(self, box=MAP, step=6):
        x1, y1, x2, y2 = box
        colours = []
        for y in range(y1, min(y2, self.height), step):
            row = self.start + (y * self.width + x1) * 4
            end = row + (x2 - x1) * 4
            colours += zip(self.raw[row:end:step * 4], self.raw[row + 1:end:step * 4], self.raw[row + 2:end:step * 4])
        return colours

    def is_drawn(self, box=MAP, flat=False):
        """Whether the box shows a map and not the empty background: that is one colour with faint squares. The new
        engine's map has large parts in one colour and nothing before its tiles: flat asks for less."""
        colours = Counter(colour for colour in self.sample(box))
        total = sum(colours.values())
        most, kinds = (0.85, 0.003) if flat else (0.62, 0.015)
        return colours.most_common(1)[0][1] <= most * total and len(colours) >= kinds * total

    def brightness(self, box=MAP):
        """Of the middle colour, 0 to 255."""
        light = sorted((r * 299 + g * 587 + b * 114) // 1000 for r, g, b in self.sample(box, 12))
        return light[len(light) // 2]

    def count(self, colour, box=MAP, near=6, step=3):
        """How many pixels have the colour."""
        r, g, b = colour
        return step * step * sum(1 for p in self.sample(box, step)
                                 if abs(p[0] - r) <= near and abs(p[1] - g) <= near and abs(p[2] - b) <= near)

    def middle_of(self, colour, box, near=12, step=3, least=25):
        """The middle of what has the colour, or None if there is hardly any."""
        x1, y1, x2, _ = box
        width = (x2 - x1 + step - 1) // step
        r, g, b = colour
        hits = [i for i, p in enumerate(self.sample(box, step))
                if abs(p[0] - r) <= near and abs(p[1] - g) <= near and abs(p[2] - b) <= near]
        if len(hits) < least:
            return None
        return (x1 + step * sum(i % width for i in hits) // len(hits),
                y1 + step * sum(i // width for i in hits) // len(hits))

    def dot_of(self, colours, box, near=12, step=3, radius=18, least=25, middle=0):
        """The middle of a small disc in one of the colours with little of them around it: the dot of the location,
        and not a button, a line or words in a blue like its own. None if there is no such disc. The first
        [middle] of the colours are those of the disc's middle, the rest of its rim: a disc has to show its middle,
        so the button of a sheet in the blue of the rim is not looked at, however large."""
        def of(p, some):
            return any(abs(p[0] - r) <= near and abs(p[1] - g) <= near and abs(p[2] - b) <= near for r, g, b in some)
        x1, y1, x2, _ = box
        width = (x2 - x1 + step - 1) // step
        hits, inside = [], set()
        for i, p in enumerate(self.sample(box, step)):
            if of(p, colours):
                at = (x1 + step * (i % width), y1 + step * (i // width))
                hits.append(at)
                if middle and of(p, colours[:middle]):
                    inside.add(at)
        cells = {}
        for at in hits:
            cells.setdefault((at[0] // (2 * radius), at[1] // (2 * radius)), []).append(at)
        if middle:
            first = sorted((c for c in cells.values() if any(at in inside for at in c)),
                           key=lambda c: sum(at in inside for at in c), reverse=True)[:12]
        else:
            first = sorted(cells.values(), key=len, reverse=True)[:12]
        for cell in first:
            inner = cell
            # A cell can have a corner of the disc only: from there it takes some steps to the middle
            for _ in range(8):
                cx, cy = sum(x for x, _ in inner) / len(inner), sum(y for _, y in inner) / len(inner)
                inner = [(x, y) for x, y in hits if (x - cx) ** 2 + (y - cy) ** 2 <= radius ** 2]
                if not inner:
                    break
            if len(inner) < least or middle and sum(at in inside for at in inner) < least // 3:
                continue
            wide = (2.5 * radius) ** 2
            around = sum(1 for x, y in hits if radius ** 2 < (x - cx) ** 2 + (y - cy) ** 2 <= wide)
            if around <= 0.6 * len(inner):
                return (round(cx), round(cy))
        return None

    def bars(self, colours, box, near=20, least=20):
        """How many stretches of at least so many pixels side by side in one of the colours the box has, over all
        its rows: a sign in the colour has some across its width, a dot or a letter in it has none."""
        x1, y1, x2, y2 = box
        count = 0
        for y in range(y1, min(y2, self.height)):
            row = self.start + (y * self.width + x1) * 4
            end = row + (x2 - x1) * 4
            run = 0
            for r, g, b in zip(self.raw[row:end:4], self.raw[row + 1:end:4], self.raw[row + 2:end:4]):
                if any(abs(r - cr) <= near and abs(g - cg) <= near and abs(b - cb) <= near for cr, cg, cb in colours):
                    run += 1
                else:
                    count += run >= least
                    run = 0
            count += run >= least
        return count

    def change(self, other, box=MAP):
        """The share of the box that looks different in the other capture."""
        mine, theirs = self.sample(box), other.sample(box)
        return sum(1 for p, q in zip(mine, theirs)
                   if abs(p[0] - q[0]) + abs(p[1] - q[1]) + abs(p[2] - q[2]) > 24) / max(1, len(mine))

"""What a capture of the emulator's screen shows of the map, in plain Python: the runner may have no imaging
library. The colours are those of mapsand.render.xml and of our own layers; the limits were measured on the
screenshots of v5.5.0-21 to -23."""
import struct
from collections import Counter

# The map below the search bar and the chips, above the buttons
MAP = (0, 480, 1080, 1700)
# With a sheet over the lower half
ABOVE_SHEET = (0, 480, 1080, 960)

PIN_RED = (0xEA, 0x43, 0x35)
LOCATION_BLUE = (45, 150, 255)

class Screen:
    """A raw screencap: width, height, format (and colour space), then RGBA."""

    def __init__(self, raw):
        self.width, self.height = struct.unpack_from("<II", raw)
        self.start = len(raw) - self.width * self.height * 4
        if self.start < 12 or not self.width:
            raise ValueError("no screen capture")
        self.raw = raw

    def sample(self, box=MAP, step=6):
        x1, y1, x2, y2 = box
        colours = []
        for y in range(y1, min(y2, self.height), step):
            row = self.start + (y * self.width + x1) * 4
            end = row + (x2 - x1) * 4
            colours += zip(self.raw[row:end:step * 4], self.raw[row + 1:end:step * 4], self.raw[row + 2:end:step * 4])
        return colours

    def is_drawn(self, box=MAP):
        """Whether the box shows a map and not the empty background: that is one colour with faint squares."""
        colours = Counter(colour for colour in self.sample(box))
        total = sum(colours.values())
        return colours.most_common(1)[0][1] <= 0.62 * total and len(colours) >= 0.015 * total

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

    def change(self, other, box=MAP):
        """The share of the box that looks different in the other capture."""
        mine, theirs = self.sample(box), other.sample(box)
        return sum(1 for p, q in zip(mine, theirs)
                   if abs(p[0] - q[0]) + abs(p[1] - q[1]) + abs(p[2] - q[2]) > 24) / max(1, len(mine))

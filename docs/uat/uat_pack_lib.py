"""Shared writer for the UAT packs: one content definition -> the .docx the business fills in
AND the .md kept in the repo, so the two can never drift.

Lifted from build-invoice-discounting-pack.py (which predates this module and still carries its
own copy of these helpers). New packs build on `Pack`:

    pack = Pack(title="…", subtitle="…", strap="…", md_title="# …", md_meta=[…])
    pack.heading("A.  Before you start"); pack.para("…"); pack.scenarios([...])
    pack.save(docx_path, md_path)

Look: title block, lettered sections, bordered tables with a shaded header row, and shaded
answer cells so the recipient can see exactly where to type.
"""
from docx import Document
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Pt, RGBColor, Cm

ACCENT = RGBColor(0x1F, 0x49, 0x7D)
GREY = "F2F2F2"
ANSWER = "FFFDF0"
WARN = "FFF4E5"

SCENARIO_HEADERS = ["#", "Try this", "What you should see", "OK?", "Your comments"]
SCENARIO_WIDTHS = [1.0, 5.6, 6.4, 1.3, 2.7]


def _shade(cell, colour):
    tcPr = cell._tc.get_or_add_tcPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), colour)
    tcPr.append(shd)


def _set_borders(table):
    tblPr = table._tbl.tblPr
    borders = OxmlElement("w:tblBorders")
    for edge in ("top", "left", "bottom", "right", "insideH", "insideV"):
        el = OxmlElement(f"w:{edge}")
        el.set(qn("w:val"), "single")
        el.set(qn("w:sz"), "4")
        el.set(qn("w:color"), "BFBFBF")
        borders.append(el)
    tblPr.append(borders)


def _runs(p, text, size=10.5, bold=False, italic=False, colour=None):
    """**bold** segments inside text."""
    for j, seg in enumerate(text.split("**")):
        if seg:
            r = p.add_run(seg)
            r.bold = bold or (j % 2 == 1)
            r.italic = italic
            r.font.size = Pt(size)
            if colour:
                r.font.color.rgb = colour


def _b(text):
    """Bold for markdown, with the whitespace kept OUTSIDE the markers so it renders."""
    lead = text[:len(text) - len(text.lstrip())]
    trail = text[len(text.rstrip()):]
    core = text.strip()
    return lead + ("**%s**" % core if core else "") + trail


class Pack:

    def __init__(self, title, subtitle, strap, md_title, md_meta):
        self.doc = Document()
        self.md = []
        normal = self.doc.styles["Normal"]
        normal.font.name = "Calibri"
        normal.font.size = Pt(10.5)
        normal.paragraph_format.space_after = Pt(6)
        for sec in self.doc.sections:
            sec.left_margin = Cm(2.0)
            sec.right_margin = Cm(2.0)
            sec.top_margin = Cm(1.8)
            sec.bottom_margin = Cm(1.8)
        self._title(title, subtitle, strap, md_title, md_meta)

    def _title(self, title, subtitle, strap, md_title, md_meta):
        p = self.doc.add_paragraph()
        p.paragraph_format.space_after = Pt(0)
        r = p.add_run(title)
        r.bold = True
        r.font.size = Pt(24)
        r.font.color.rgb = ACCENT
        p = self.doc.add_paragraph()
        p.paragraph_format.space_after = Pt(2)
        r = p.add_run(subtitle)
        r.font.size = Pt(13)
        r.font.color.rgb = RGBColor(0x59, 0x59, 0x59)
        p = self.doc.add_paragraph()
        p.paragraph_format.space_after = Pt(10)
        r = p.add_run(strap)
        r.font.size = Pt(9.5)
        r.font.color.rgb = RGBColor(0x59, 0x59, 0x59)
        self.md += [md_title, ""] + list(md_meta) + [""]

    # ---- blocks --------------------------------------------------------------
    def para(self, text="", size=10.5, bold=False, italic=False, after=6, colour=None):
        p = self.doc.add_paragraph()
        p.paragraph_format.space_after = Pt(after)
        if text:
            _runs(p, text, size, bold, italic, colour)
            self.md.append((_b(text) if bold else text) + "\n")
        return p

    def heading(self, text, size=14, space_before=16, level=2):
        p = self.doc.add_paragraph()
        p.paragraph_format.space_before = Pt(space_before)
        p.paragraph_format.space_after = Pt(6)
        r = p.add_run(text)
        r.bold = True
        r.font.size = Pt(size)
        r.font.color.rgb = ACCENT
        self.md.append("#" * level + " " + text.replace("  ", " ") + "\n")
        return p

    def sub(self, text):
        """A bold run-in sub-heading (### in markdown)."""
        self.para(text, bold=True, after=3)
        self.md[-1] = "### " + text + "\n"

    def bullet(self, text, bold_prefix=None):
        p = self.doc.add_paragraph(style="List Bullet")
        p.paragraph_format.space_after = Pt(3)
        if bold_prefix:
            r = p.add_run(bold_prefix)
            r.bold = True
            r.font.size = Pt(10.5)
        _runs(p, text)
        self.md.append("- " + (_b(bold_prefix) if bold_prefix else "") + text)
        return p

    def end_bullets(self):
        self.md.append("")

    def table(self, headers, rows, widths=None, answer_cols=(), header_fill=GREY):
        t = self.doc.add_table(rows=1, cols=len(headers))
        t.alignment = WD_TABLE_ALIGNMENT.CENTER
        _set_borders(t)
        hdr = t.rows[0].cells
        for i, h in enumerate(headers):
            hdr[i].text = ""
            p = hdr[i].paragraphs[0]
            p.paragraph_format.space_after = Pt(2)
            r = p.add_run(h)
            r.bold = True
            r.font.size = Pt(9.5)
            _shade(hdr[i], header_fill)
        for row in rows:
            cells = t.add_row().cells
            for i, val in enumerate(row):
                cells[i].text = ""
                p = cells[i].paragraphs[0]
                p.paragraph_format.space_after = Pt(2)
                _runs(p, str(val), size=9.5)
                if i in answer_cols:
                    _shade(cells[i], ANSWER)
        if widths:
            for r_ in t.rows:
                for i, w in enumerate(widths):
                    r_.cells[i].width = Cm(w)
        self.md.append("| " + " | ".join(h or " " for h in headers) + " |")
        self.md.append("|" + "---|" * len(headers))
        for row in rows:
            self.md.append("| " + " | ".join(str(v).replace("|", "\\|") or " " for v in row) + " |")
        self.md.append("")
        return t

    def scenarios(self, rows):
        """rows: (number, try-this, what-you-should-see); OK? and comments are answer cells."""
        self.table(SCENARIO_HEADERS, [[n, a, b, "", ""] for n, a, b in rows],
                   widths=SCENARIO_WIDTHS, answer_cols=(3, 4))

    def callout(self, lines):
        """lines: list of (text, bold) tuples in a shaded box."""
        t = self.doc.add_table(rows=1, cols=1)
        _set_borders(t)
        c = t.rows[0].cells[0]
        _shade(c, WARN)
        c.text = ""
        for k, (text, bold) in enumerate(lines):
            p = c.paragraphs[0] if k == 0 else c.add_paragraph()
            p.paragraph_format.space_after = Pt(3)
            _runs(p, text, size=10, bold=bold)
        self.doc.add_paragraph().paragraph_format.space_after = Pt(2)
        for text, bold in lines:
            self.md.append("> " + (_b(text) if bold else text))
            self.md.append(">")
        self.md[-1] = ""
        return t

    def answer_box(self, height_lines=4):
        t = self.doc.add_table(rows=1, cols=1)
        _set_borders(t)
        c = t.rows[0].cells[0]
        _shade(c, ANSWER)
        c.text = ""
        for i in range(height_lines):
            p = c.paragraphs[0] if i == 0 else c.add_paragraph()
            p.paragraph_format.space_after = Pt(2)
            if i == 0:
                r = p.add_run("(type here)")
                r.font.size = Pt(9.5)
                r.italic = True
                r.font.color.rgb = RGBColor(0x88, 0x88, 0x88)
        self.md.append("_(type here)_\n")
        return t

    def page_break(self):
        self.doc.add_page_break()
        self.md.append("---\n")

    def save(self, docx_path, md_path):
        self.doc.save(docx_path)
        with open(md_path, "w", encoding="utf-8", newline="\n") as fh:
            fh.write("\n".join(self.md).rstrip() + "\n")
        print("saved:", docx_path)
        print("saved:", md_path)

"""2D PDF & Office Mathematical Equation Reconstructor (to valid LaTeX for KaTeX).

Handles:
- Unicode Mathematical Alphanumeric Symbols (U+1D400-U+1D7FF) via NFKC normalization.
- Stacked fractions anchored to real PDF horizontal drawing bars (including nested fractions
  and side-by-side fractions like (q / 4πεR) × (Q / 2πR)).
- Big operators (∫, ∬, ∭, ∮, ∑, ∏) with upper/lower limits positioned above/below/upper-right.
- True superscripts and subscripts detected from PyMuPDF font flags, font size ratio, and
  vertical baseline offset.
- Combining accents (overbar V̅ -> \\bar{V}, vector arrows -> \\vec{v}, hats -> \\hat{x}).
- Matrix / bracket / complex layout detection for honest source-image fallback.
- Word OMML (m:oMath / m:oMathPara) XML -> LaTeX conversion.
- Plain/Unicode math normalization for Excel & Word runs without breaking existing LaTeX.
"""

from __future__ import annotations

import math
import re
import unicodedata
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional, Sequence, Tuple

import pymupdf as fitz


# Known math fonts (substrings, lowercase)
_MATH_FONT_HINTS = (
    "cambria math",
    "cambriamath",
    "symbol",
    "cmmi",
    "cmsy",
    "cmex",
    "cmr",
    "stix",
    "mt extra",
    "mte",
    "mathjax",
    "euler",
    "dejavu math",
    "latin modern math",
    "asana math",
    "xits",
)

# Exact Unicode -> LaTeX command map for math mode
_UNICODE_TO_LATEX: Dict[str, str] = {
    "α": r"\alpha ",
    "β": r"\beta ",
    "γ": r"\gamma ",
    "δ": r"\delta ",
    "ε": r"\epsilon ",
    "ϵ": r"\epsilon ",
    "ζ": r"\zeta ",
    "η": r"\eta ",
    "θ": r"\theta ",
    "ϑ": r"\vartheta ",
    "ι": r"\iota ",
    "κ": r"\kappa ",
    "λ": r"\lambda ",
    "μ": r"\mu ",
    "µ": r"\mu ",
    "ν": r"\nu ",
    "ξ": r"\xi ",
    "π": r"\pi ",
    "ϖ": r"\varpi ",
    "ρ": r"\rho ",
    "ϱ": r"\varrho ",
    "σ": r"\sigma ",
    "ς": r"\varsigma ",
    "τ": r"\tau ",
    "υ": r"\upsilon ",
    "φ": r"\phi ",
    "ϕ": r"\varphi ",
    "χ": r"\chi ",
    "ψ": r"\psi ",
    "ω": r"\omega ",
    "Γ": r"\Gamma ",
    "Δ": r"\Delta ",
    "𝛥": r"\Delta ",
    "Θ": r"\Theta ",
    "Λ": r"\Lambda ",
    "Ξ": r"\Xi ",
    "Π": r"\Pi ",
    "Σ": r"\Sigma ",
    "Υ": r"\Upsilon ",
    "Φ": r"\Phi ",
    "Ψ": r"\Psi ",
    "Ω": r"\Omega ",
    "∫": r"\int",
    "∬": r"\iint",
    "∭": r"\iiint",
    "∮": r"\oint",
    "∑": r"\sum",
    "∏": r"\prod",
    "∞": r"\infty ",
    "∂": r"\partial ",
    "∇": r"\nabla ",
    "±": r"\pm ",
    "∓": r"\mp ",
    "×": r"\times ",
    "⋅": r"\cdot ",
    "·": r"\cdot ",
    "÷": r"\div ",
    "≤": r"\leq ",
    "≥": r"\geq ",
    "≠": r"\neq ",
    "≈": r"\approx ",
    "≡": r"\equiv ",
    "∝": r"\propto ",
    "∼": r"\sim ",
    "→": r"\to ",
    "←": r"\leftarrow ",
    "↔": r"\leftrightarrow ",
    "⇒": r"\Rightarrow ",
    "⇔": r"\Leftrightarrow ",
    "∈": r"\in ",
    "∉": r"\notin ",
    "⊂": r"\subset ",
    "⊆": r"\subseteq ",
    "∪": r"\cup ",
    "∩": r"\cap ",
    "∀": r"\forall ",
    "∃": r"\exists ",
    "∠": r"\angle ",
    "⊥": r"\perp ",
    "∥": r"\parallel ",
    "°": r"^{\circ}",
    "−": "-",
    "–": "-",
    "√": r"\sqrt",
    "⟨": r"\langle ",
    "⟩": r"\rangle ",
    "′": "'",
    "″": "''",
    "∗": r"\ast ",
    "⊕": r"\oplus ",
    "⊗": r"\otimes ",
    "∗": r"\ast ",
    "…": r"\dots ",
    "⋯": r"\cdots ",
    "→": r"\to ",
    "⇒": r"\Rightarrow ",
    "∼": r"\sim ",
}

# Combining diacritics that follow a base character in PDF text extraction
_COMBINING_TO_LATEX: Dict[str, str] = {
    "\u0304": "bar",       # macron / overbar (e.g., V̅)
    "\u0305": "overline",  # overline
    "\u20d7": "vec",       # vector arrow
    "\u0302": "hat",       # hat
    "\u0303": "tilde",     # tilde
    "\u0307": "dot",       # dot
    "\u0308": "ddot",      # double dot
}

_BIG_OPERATORS = {"∫", "∬", "∭", "∮", "∑", "∏"}

# Unicode superscript / subscript character translation tables (for Excel / plain text fallback)
_SUP_MAP = {
    "⁰": "0", "¹": "1", "²": "2", "³": "3", "⁴": "4", "⁵": "5", "⁶": "6", "⁷": "7", "⁸": "8", "⁹": "9",
    "⁺": "+", "⁻": "-", "⁼": "=", "⁽": "(", "⁾": ")", "ⁿ": "n", "ⁱ": "i",
}
_SUB_MAP = {
    "₀": "0", "₁": "1", "₂": "2", "₃": "3", "₄": "4", "₅": "5", "₆": "6", "₇": "7", "₈": "8", "₉": "9",
    "₊": "+", "₋": "-", "₌": "=", "₍": "(", "₎": ")",
    "ₐ": "a", "ₑ": "e", "ₕ": "h", "ᵢ": "i", "ⱼ": "j", "ₖ": "k", "ₗ": "l", "ₘ": "m",
    "ₙ": "n", "ₒ": "o", "ₚ": "p", "ᵣ": "r", "ₛ": "s", "ₜ": "t", "ᵤ": "u", "ᵥ": "v", "ₓ": "x",
}

_PAGE_NOISE_RE = re.compile(
    r"^\s*(?:page\s+\d+(?:\s+of\s+\d+)?|\d+\s*/\s*\d+|-\s*\d+\s*-)\s*$",
    re.IGNORECASE,
)


@dataclass
class SpanAtom:
    text: str
    bbox: Tuple[float, float, float, float]
    size: float
    font: str
    flags: int
    is_math_node: bool = False
    latex: str = ""
    is_display_candidate: bool = False
    consumed: bool = False

    @property
    def x0(self) -> float:
        return self.bbox[0]

    @property
    def y0(self) -> float:
        return self.bbox[1]

    @property
    def x1(self) -> float:
        return self.bbox[2]

    @property
    def y1(self) -> float:
        return self.bbox[3]

    @property
    def cx(self) -> float:
        return (self.bbox[0] + self.bbox[2]) / 2.0

    @property
    def cy(self) -> float:
        return (self.bbox[1] + self.bbox[3]) / 2.0

    @property
    def height(self) -> float:
        return max(0.0, self.bbox[3] - self.bbox[1])

    @property
    def width(self) -> float:
        return max(0.0, self.bbox[2] - self.bbox[0])


# Standard Adobe Symbol font Private Use Area (0xF020..0xF0FE) -> exact Unicode mapping.
# Matrix bracket extension pieces (0xF0E6..0xF0FE) are intentionally NOT mapped to ASCII so
# matrix options are flagged for crisp original-PDF cell cropping.
_SYMBOL_PUA_MAP: Dict[str, str] = {
    "\uf020": " ",
    "\uf021": "!",
    "\uf022": "∀",
    "\uf023": "#",
    "\uf024": "∃",
    "\uf025": "%",
    "\uf026": "&",
    "\uf028": "(",
    "\uf029": ")",
    "\uf02a": "∗",
    "\uf02b": "+",
    "\uf02c": ",",
    "\uf02d": "−",
    "\uf02e": ".",
    "\uf02f": "/",
    "\uf03a": ":",
    "\uf03b": ";",
    "\uf03c": "<",
    "\uf03d": "=",
    "\uf03e": ">",
    "\uf03f": "?",
    "\uf05b": "[",
    "\uf05d": "]",
    "\uf07b": "{",
    "\uf07c": "|",
    "\uf07d": "}",
    "\uf07e": "∼",
    "\uf0a2": "′",
    "\uf0a3": "≤",
    "\uf0a4": "/",
    "\uf0a5": "∞",
    "\uf0a8": "♦",
    "\uf0ab": "↔",
    "\uf0ac": "←",
    "\uf0ad": "↑",
    "\uf0ae": "→",
    "\uf0af": "↓",
    "\uf0b0": "°",
    "\uf0b1": "±",
    "\uf0b2": "″",
    "\uf0b3": "≥",
    "\uf0b4": "×",
    "\uf0b5": "∝",
    "\uf0b6": "∂",
    "\uf0b7": "⋅",
    "\uf0b8": "÷",
    "\uf0b9": "≠",
    "\uf0ba": "≡",
    "\uf0bb": "≈",
    "\uf0bc": "…",
    "\uf0c4": "⊗",
    "\uf0c5": "⊕",
    "\uf0c6": "∅",
    "\uf0c7": "∩",
    "\uf0c8": "∪",
    "\uf0c9": "⊃",
    "\uf0ca": "⊇",
    "\uf0cb": "⊄",
    "\uf0cc": "⊂",
    "\uf0cd": "⊆",
    "\uf0ce": "∈",
    "\uf0cf": "∉",
    "\uf0d0": "∠",
    "\uf0d1": "∇",
    "\uf0d5": "∏",
    "\uf0d6": "√",
    "\uf0d7": "⋅",
    "\uf0db": "⇔",
    "\uf0dc": "⇐",
    "\uf0dd": "⇑",
    "\uf0de": "⇒",
    "\uf0df": "⇓",
    "\uf0e1": "⟨",
    "\uf0e5": "∑",
    "\uf0f1": "⟩",
    "\uf0f2": "∫",
    "\uf061": "α",
    "\uf062": "β",
    "\uf067": "γ",
    "\uf064": "δ",
    "\uf065": "ε",
    "\uf07a": "ζ",
    "\uf068": "η",
    "\uf071": "θ",
    "\uf06b": "κ",
    "\uf06c": "λ",
    "\uf06d": "μ",
    "\uf06e": "ν",
    "\uf078": "ξ",
    "\uf070": "π",
    "\uf072": "ρ",
    "\uf073": "σ",
    "\uf074": "τ",
    "\uf075": "υ",
    "\uf066": "φ",
    "\uf063": "χ",
    "\uf079": "ψ",
    "\uf077": "ω",
    "\uf044": "Δ",
    "\uf047": "Γ",
    "\uf051": "Θ",
    "\uf04c": "Λ",
    "\uf058": "Ξ",
    "\uf050": "Π",
    "\uf053": "Σ",
    "\uf059": "Ψ",
    "\uf057": "Ω",
}


def decode_symbol_font_text(text: str, font_name: str = "") -> str:
    """Decode known Adobe Symbol-font PUA codepoints (e.g. U+F03D -> '=', U+F02B -> '+').

    Leaves matrix-piece glyphs (U+F0E6..U+F0FE) intact so downstream crop logic catches matrices.
    """
    if not text:
        return ""
    fl = (font_name or "").lower()
    is_sym = "symbol" in fl
    if not is_sym and not any(ch in _SYMBOL_PUA_MAP for ch in text):
        return text
    out: List[str] = []
    for ch in text:
        if ch in _SYMBOL_PUA_MAP:
            out.append(_SYMBOL_PUA_MAP[ch])
        else:
            out.append(ch)
    return "".join(out)


# Regex matching replacement glyphs, tofu/box placeholders, PUA glyphs (missing ToUnicode math fonts),
# control characters, and matrix bracket pieces that indicate corrupted PDF font decoding.
_CORRUPT_GLYPH_RE = re.compile(r"[\ufffd\u239b-\u23b3\u25a0-\u25ff\ue000-\uf8ff\x00-\x08\x0b\u000c\x0e-\x1f\x7f-\x9f]")


def has_corrupted_math_text(text: str) -> Tuple[bool, Optional[str]]:
    """Return (is_corrupted, reason) when extracted text contains broken font encodings or malformed math."""
    if not text:
        return False, None
    if _CORRUPT_GLYPH_RE.search(text):
        return True, "Corrupted PDF font glyphs or missing Unicode characters (□/▯/PUA) detected."
    # Unbalanced LaTeX braces
    if text.count("{") != text.count("}"):
        return True, "Unbalanced mathematical grouping braces detected."
    # Empty fraction numerator or denominator
    if re.search(r"\\frac\s*\{\s*\}|\\frac\s*\{[^{}]*\}\s*\{\s*\}", text):
        return True, "Incomplete fraction detected during extraction."
    # Malformed repeated glyph token typical of broken Type1/MT-Extra math font mappings (e.g. y_{t} y_{t} ...)
    if len(re.findall(r"\by_\{t\}", text)) >= 2:
        return True, "Possible corrupted math font mapping detected (repeated garbled symbols)."
    # Suspicious dangling \frac with empty/adjacent stray omega/s^0 pattern
    if re.search(r"\\frac\{[^{}]*[+\-−]\}\{[^{}]*\}\s*\\frac\{", text):
        return True, "Complex or potentially misgrouped fraction detected."
    return False, None


def has_nested_fraction(text: str) -> bool:
    """Return True when LaTeX contains a fraction nested inside another fraction."""
    if not text or r"\frac" not in text:
        return False
    idx = 0
    while True:
        pos = text.find(r"\frac", idx)
        if pos == -1:
            return False
        # Parse numerator brace group and denominator brace group
        cursor = pos + 5
        for _ in range(2):
            while cursor < len(text) and text[cursor].isspace():
                cursor += 1
            if cursor >= len(text) or text[cursor] != "{":
                return True  # Malformed \frac
            depth = 1
            start = cursor + 1
            cursor += 1
            while cursor < len(text) and depth > 0:
                if text[cursor] == "{":
                    depth += 1
                elif text[cursor] == "}":
                    depth -= 1
                cursor += 1
            if depth != 0:
                return True
            group_inner = text[start : cursor - 1]
            if r"\frac" in group_inner:
                return True
        idx = pos + 5


def _is_math_alphanumeric(ch: str) -> bool:
    cp = ord(ch)
    return 0x1D400 <= cp <= 0x1D7FF


def _is_math_font(font_name: str) -> bool:
    fl = (font_name or "").lower()
    return any(h in fl for h in _MATH_FONT_HINTS)


def _normalize_single_char(ch: str) -> str:
    if _is_math_alphanumeric(ch):
        # NFKC maps mathematical italic/bold Q -> Q, x -> x, π -> π, Δ -> Δ, etc.
        norm = unicodedata.normalize("NFKC", ch)
        return norm
    return ch


def normalize_math_unicode(text: str) -> str:
    """Normalize mathematical alphanumeric glyphs (U+1D400..U+1D7FF) without losing operators."""
    if not text:
        return ""
    out: List[str] = []
    for ch in text:
        out.append(_normalize_single_char(ch))
    return "".join(out)


def _text_to_latex_tokens(raw_text: str) -> str:
    """Convert raw text (including combining overbars/arrows and Greek/math symbols) to valid LaTeX."""
    if not raw_text:
        return ""
    # Process char-by-char so combining diacritics wrap the preceding character
    tokens: List[str] = []
    i = 0
    n = len(raw_text)
    while i < n:
        ch = _normalize_single_char(raw_text[i])
        # Handle combining marks attached to this character
        comb_cmds: List[str] = []
        while i + 1 < n and raw_text[i + 1] in _COMBINING_TO_LATEX:
            comb_cmds.append(_COMBINING_TO_LATEX[raw_text[i + 1]])
            i += 1
        if ch in _UNICODE_TO_LATEX:
            piece = _UNICODE_TO_LATEX[ch].rstrip()
            # Keep trailing space only for named commands followed by a letter
            is_cmd = piece.startswith("\\") and len(piece) > 1 and piece[-1].isalpha()
            token = piece + (" " if is_cmd else "")
        elif ch in ("{", "}", "%", "#", "&", "_"):
            token = "\\" + ch
        else:
            token = ch
        for cmd in comb_cmds:
            inner = token.strip()
            token = rf"\{cmd}{{{inner}}}"
        tokens.append(token)
        i += 1

    res = "".join(tokens)
    # Clean redundant whitespace immediately before punctuation / closing parens
    res = re.sub(r"\\([a-zA-Z]+)\s+(?=[0-9+\-*/=(),.\]\}_^])", r"\\\1", res)
    # Convert "dx", "dy", "dt", "dz" spacing gently when preceded by expr
    res = re.sub(r"\s{2,}", " ", res)
    return res.strip()


def _has_math_chars(s: str) -> bool:
    for ch in s:
        if _is_math_alphanumeric(ch):
            return True
        if ch in _UNICODE_TO_LATEX or ch in _COMBINING_TO_LATEX or ch in _SUP_MAP or ch in _SUB_MAP:
            return True
    return False


def _is_pure_math_span(atom: SpanAtom) -> bool:
    if atom.is_math_node:
        return True
    t = atom.text.strip()
    if not t:
        return False
    if _is_math_font(atom.font):
        return True
    if _has_math_chars(t):
        return True
    return False


def _rects_overlap(a: Tuple[float, float, float, float], b: Tuple[float, float, float, float], pad: float = 0.0) -> bool:
    return not (
        a[2] + pad < b[0]
        or a[0] - pad > b[2]
        or a[3] + pad < b[1]
        or a[1] - pad > b[3]
    )


def _union_rect(a: Tuple[float, float, float, float], b: Tuple[float, float, float, float]) -> Tuple[float, float, float, float]:
    return (min(a[0], b[0]), min(a[1], b[1]), max(a[2], b[2]), max(a[3], b[3]))


def _is_script_atom(atom: SpanAtom, base_size: float, base_cy: float) -> Optional[str]:
    """Return 'sup', 'sub', or None relative to the local baseline atom."""
    if atom.is_math_node:
        return None
    txt = atom.text.strip()
    if not txt:
        return None
    # Guard against mistaking ordinary punctuation or full-size characters for scripts
    if atom.size >= base_size * 0.88:
        return None
    # Combining / standalone short script tokens
    dy = atom.cy - base_cy
    if (atom.flags & 1) and dy <= 1.2:
        return "sup"
    if dy <= -1.6:
        return "sup"
    if dy >= 1.8:
        return "sub"
    return None


def _clean_latex_spaces(expr: str) -> str:
    expr = expr.strip()
    # Avoid trailing space before closing brace or caret/underscore
    expr = re.sub(r"\s+([\}\)\]\^_])", r"\1", expr)
    expr = re.sub(r"([\{\(\[])\s+", r"\1", expr)
    expr = re.sub(r"\\([a-zA-Z]+)\s+(?=[\\\{\}\)\]\^_=+\-*/.,0-9])", r"\\\1", expr)
    # Collapse repeated spaces
    expr = re.sub(r"\s{2,}", " ", expr)
    # Keep thin space before differential d<var> at end of integral
    expr = re.sub(r"(?<=[\)\}\w])\s*d([xyztruvsθφωα])\b", r"\\,d\1", expr)
    # Always brace \sqrt arguments like \sqrt3 -> \sqrt{3}, \sqrt-1 -> \sqrt{-1}, \sqrt2x -> \sqrt{2}x
    expr = re.sub(r"\\sqrt\s*(-?\d+)", r"\\sqrt{\1}", expr)
    # Collapse accidental doubled accent macros (e.g., \vec{\vec{B}} -> \vec{B})
    expr = re.sub(r"\\(vec|bar|hat|tilde|dot|ddot|overline)\{\\\1\{([^{}]+)\}\}", r"\\\1{\2}", expr)
    return expr.strip()


def _atoms_to_inline_latex(atoms: List[SpanAtom], base_size: Optional[float] = None) -> str:
    """Convert an ordered horizontal list of SpanAtoms into a single LaTeX expression."""
    if not atoms:
        return ""
    atoms = sorted(atoms, key=lambda a: (a.x0, a.y0))
    if base_size is None:
        non_node_sizes = [a.size for a in atoms if not a.is_math_node and a.text.strip()]
        base_size = max(non_node_sizes) if non_node_sizes else 12.0

    # Establish baseline center Y from largest non-node atoms
    base_atoms = [a for a in atoms if not a.is_math_node and a.size >= base_size * 0.90 and a.text.strip()]
    base_cy = sum(a.cy for a in base_atoms) / len(base_atoms) if base_atoms else sum(a.cy for a in atoms) / len(atoms)

    parts: List[str] = []
    i = 0
    while i < len(atoms):
        a = atoms[i]
        if a.is_math_node:
            parts.append(a.latex)
            i += 1
            continue

        txt = a.text
        if not txt.strip():
            i += 1
            continue

        role = _is_script_atom(a, base_size, base_cy)
        if role in ("sup", "sub"):
            # Gather consecutive script atoms of the same role (e.g. "20", "26" split across spans)
            script_chunks = [_text_to_latex_tokens(txt)]
            j = i + 1
            while j < len(atoms) and not atoms[j].is_math_node and _is_script_atom(atoms[j], base_size, base_cy) == role:
                script_chunks.append(_text_to_latex_tokens(atoms[j].text))
                j += 1
            joined = "".join(script_chunks).strip()
            if joined:
                op = "^" if role == "sup" else "_"
                if parts and parts[-1].endswith(" "):
                    parts[-1] = parts[-1].rstrip()
                parts.append(f"{op}{{{joined}}}")
            i = j
            continue

        # Update local baseline slightly when encountering normal-sized text
        if a.size >= base_size * 0.90:
            base_cy = a.cy
        tok = _text_to_latex_tokens(txt)
        if tok:
            parts.append(tok)
        i += 1

    # Join with smart spacing (don't insert spurious spaces between base and ^/_)
    res = ""
    for p in parts:
        if not p:
            continue
        if not res:
            res = p
        elif p.startswith("^") or p.startswith("_"):
            res = res.rstrip() + p
        elif res.endswith("{") or res.endswith("(") or res.endswith("[") or p.startswith((")", "]", ",", ".", ";", ":")):
            res = res + p
        elif res.endswith("\\") or re.search(r"\\[a-zA-Z]+$", res):
            # Ensure macro name doesn't glue directly to an ASCII letter
            if p[0].isalpha():
                res = res + " " + p
            else:
                res = res + p
        else:
            # Put single space only when separating operators/macros cleanly
            if re.match(r"^[=+\-*/<>]|^\\(?:times|cdot|pm|mp|approx|equiv|leq|geq|neq|to|Rightarrow|Leftrightarrow)\b", p):
                res = res.rstrip() + " " + p
            elif re.search(r"(?:[=+\-<>]|\\(?:times|cdot|pm|mp|approx|equiv|leq|geq|neq|to|Rightarrow|Leftrightarrow))\s*$", res):
                res = res.rstrip() + " " + p
            elif res.endswith("}") and p[0].isalpha() and not re.match(r"^\\(?:frac|int|sum|prod|sqrt)\b", p):
                res = res + " " + p
            else:
                res = res + p
    return _clean_latex_spaces(res)


def _format_mixed_row_to_text_and_math(atoms: List[SpanAtom]) -> Tuple[str, bool, bool]:
    """Convert one horizontal row of atoms into text with $...$ or $$...$$ LaTeX.

    Returns (formatted_text, is_display_math, has_uncertain_math).
    """
    if not atoms:
        return "", False, False
    atoms = sorted(atoms, key=lambda a: (a.x0, a.y0))

    # Skip pure whitespace
    atoms = [a for a in atoms if a.is_math_node or a.text.strip()]
    if not atoms:
        return "", False, False

    has_node = any(a.is_math_node for a in atoms)
    has_display_node = any(a.is_display_candidate for a in atoms)

    # Check if the whole row is a standalone math equation (e.g. Q65 integral row or Q15 fraction option)
    non_math_words = [
        a.text.strip()
        for a in atoms
        if not a.is_math_node
        and not _is_pure_math_span(a)
        and re.search(r"[A-Za-z]{3,}", a.text)
        and not re.match(r"^\(?[A-Ea-e]\)?$", a.text.strip())
    ]
    # Keep option prefix "(A)" outside math mode!
    opt_prefix = ""
    work = atoms
    first_txt = work[0].text.strip() if not work[0].is_math_node else ""
    if re.match(r"^(?:\([A-Ea-e]\)|[A-Ea-e][\.\)])$", first_txt):
        opt_prefix = first_txt
        work = work[1:]
        if not work:
            return opt_prefix, False, False

    # Pure equation line (has stacked fraction/integral and no prose words)
    if has_display_node and not non_math_words:
        # Handle side-by-side expressions like (q / 4πεR) × (Q / 2πR)
        expr = _atoms_to_inline_latex(work)
        # Option lines remain inline math so "(A) <frac>" sits cleanly side-by-side;
        # standalone equation lines use display math $$...$$
        if opt_prefix:
            return f"{opt_prefix} ${expr}$", False, False
        return f"$${expr}$$", True, False

    # Determine local base size for inline super/sub detection inside text+math rows
    normal_sizes = [a.size for a in work if not a.is_math_node and a.text.strip()]
    base_size = max(normal_sizes) if normal_sizes else 12.0
    # Prefer median/mode near 12pt rather than occasional 16pt punctuation
    size_counts: Dict[int, int] = {}
    for s in normal_sizes:
        k = int(round(s * 2))
        size_counts[k] = size_counts.get(k, 0) + 1
    if size_counts:
        mode_sz = max(size_counts.items(), key=lambda kv: kv[1])[0] / 2.0
        base_size = mode_sz

    # Build contiguous runs of prose vs math so normal English stays plain text
    def is_math_token(a: SpanAtom, prev_is_math: bool, next_atom: Optional[SpanAtom]) -> bool:
        if a.is_math_node:
            return True
        if _is_math_font(a.font):
            # Single plain punctuation like "," or "." next to English is prose
            if a.text.strip() in (",", ".", ";", ":", ")", "(") and not prev_is_math:
                return False
            return True
        if _has_math_chars(a.text):
            return True
        # Script atoms belong to math mode
        if a.size < base_size * 0.87 and ((a.flags & 1) or True):
            t = a.text.strip()
            if re.match(r"^[0-9a-zA-Z+\-−=]+$", t):
                return True
        # Single-letter italic variable (e.g. "R" in "radius R carries")
        t = a.text.strip()
        if (a.flags & 2) and re.fullmatch(r"[A-Za-z]", t):
            return True
        # Inline operators/parentheses directly adjacent to a math run
        if prev_is_math and re.fullmatch(r"[=+\-−*/^_0-9().]+", t):
            if t in (".", ",", ":", ";", ")"):
                return False
            return True
        if next_atom and _is_pure_math_span(next_atom) and t in ("(", "["):
            return True
        return False

    # First compute baseline Y for script detection
    base_candidates = [a for a in work if not a.is_math_node and abs(a.size - base_size) <= 1.5 and a.text.strip()]
    line_base_cy = (
        sum(a.cy for a in base_candidates) / len(base_candidates)
        if base_candidates
        else sum(a.cy for a in work) / len(work)
    )

    segments: List[Tuple[str, List[SpanAtom]]] = []
    prev_math = False
    for idx, atom in enumerate(work):
        nxt = work[idx + 1] if idx + 1 < len(work) else None
        cur_math = is_math_token(atom, prev_math, nxt)
        kind = "math" if cur_math else "text"
        # Check horizontal gap between two adjacent tokens; huge gap preserves inline option spacing
        if segments and segments[-1][0] == kind:
            prev_atom = segments[-1][1][-1]
            gap = atom.x0 - prev_atom.x1
            if gap >= 20.0 and kind == "text":
                segments.append(("text", [SpanAtom(text="   ", bbox=atom.bbox, size=base_size, font="", flags=0)]))
                segments[-1][1].append(atom)
            elif gap >= 20.0 and kind == "math":
                segments.append(("text", [SpanAtom(text="   ", bbox=atom.bbox, size=base_size, font="", flags=0)]))
                segments.append(("math", [atom]))
            else:
                segments[-1][1].append(atom)
        else:
            segments.append((kind, [atom]))
        prev_math = cur_math

    out_chunks: List[str] = []
    if opt_prefix:
        out_chunks.append(opt_prefix)

    # Check if segment contains multi-word English prose accidentally glued into a math font run
    # (e.g., "The work done during the process is ______ µJ")
    def _emit_prose_with_inline_math(text_val: str) -> str:
        # Split into tokens preserving spaces; only wrap tokens with math chars/Greek symbols
        out = []
        for tok in re.split(r"(\s+)", text_val):
            if not tok or tok.isspace():
                out.append(tok)
            elif _has_math_chars(tok):
                # Separate trailing unit letters like "µJ" -> "$\mu$J"
                m_u = re.match(r"^([^\w]*[µμΩπΔθαβγλϵε]+)([A-Za-z]*)$", tok)
                if m_u and m_u.group(2):
                    out.append(f"${_text_to_latex_tokens(m_u.group(1))}${m_u.group(2)}")
                else:
                    out.append(f"${_text_to_latex_tokens(tok)}$")
            else:
                out.append(tok)
        return "".join(out)

    for idx, (kind, seg_atoms) in enumerate(segments):
        if kind == "text":
            raw_joined = ""
            for sa in seg_atoms:
                if raw_joined and sa.x0 - prev_x1 >= 18.0 and not raw_joined.endswith("   "):
                    raw_joined += "   "
                elif raw_joined and not raw_joined.endswith(" ") and not sa.text.startswith(" ") and sa.text.strip() not in (",", ".", ";", ":", ")", "?", "!"):
                    raw_joined += " "
                raw_joined += sa.text
                prev_x1 = sa.x1
            out_chunks.append(raw_joined)
        else:
            joined_plain = "".join(sa.text for sa in seg_atoms if not sa.is_math_node)
            has_any_node = any(sa.is_math_node for sa in seg_atoms)
            if not has_any_node and len(re.findall(r"\b[A-Za-z]{3,}\b", joined_plain)) >= 2:
                out_chunks.append(_emit_prose_with_inline_math(joined_plain))
                continue
            # Check if segment is just a standalone single ASCII operator/number with no node/symbol
            latex = _atoms_to_inline_latex(seg_atoms, base_size=base_size)
            # Re-check script positioning relative to line_base_cy when a segment starts directly with a superscript/subscript
            first_a = seg_atoms[0]
            if (
                not first_a.is_math_node
                and first_a.size < base_size * 0.87
                and idx > 0
                and segments[idx - 1][0] == "text"
            ):
                role = _is_script_atom(first_a, base_size, line_base_cy)
                if role == "sup" and not latex.startswith("^"):
                    latex = f"^{{{latex}}}"
                elif role == "sub" and not latex.startswith("_"):
                    latex = f"_{{{latex}}}"
            if not latex:
                continue
            # If the previous chunk is plain text ending with a variable/digit and this is a bare superscript/subscript,
            # glue them into one clean inline math expression: "E(X" + "^{2}" -> "E(X$^{2}$"
            if latex.startswith(("^{", "_{")):
                out_chunks.append(f"${latex}$")
            else:
                out_chunks.append(f"${latex}$")

    # Assemble chunks preserving natural English spacing around $...$
    final = ""
    for ch in out_chunks:
        if not ch:
            continue
        if not final:
            final = ch
            continue
        stripped_ch = ch.lstrip()
        if stripped_ch.startswith(("^", "_")) or (ch.startswith("$^") or ch.startswith("$_")):
            final = final.rstrip() + ch
        elif stripped_ch in (",", ".", ";", ":", ")", "?", "!") or (stripped_ch.startswith((",", ".", ";", ":", ")", "?", "!")) and not ch.startswith("   ")):
            final = final.rstrip() + stripped_ch
        elif final.endswith(("(", "[", " ", "   ")):
            final = final + stripped_ch
        elif final.endswith("$") and ch.startswith("$"):
            final = final + " " + stripped_ch
        else:
            final = final + " " + ch

    # Clean minor artifacts like "$ )$" -> "$)$" and double spaces
    final = re.sub(r"\s{2,}(?![A-Ea-e][\.\)]|\([A-Ea-e]\))", " ", final)
    final = re.sub(r"\(\s+\$", "($", final)
    final = re.sub(r"\$\s+\)", "$)", final)
    final = re.sub(r"\$\s+([.,;:?!])", r"$\1", final)
    # Merge adjacent superscript/subscript math glued to a single letter or ")" like "X $^{2}$" -> "$X^{2}$"
    final = re.sub(r"\b([A-Za-z0-9])\s*\$\^\{([^}]+)\}\$", r"$\1^{\2}$", final)
    final = re.sub(r"\)\s*\$\^\{([^}]+)\}\$", r"$)^{{\1}}$".replace("{{", "{").replace("}}", "}"), final)
    # Merge adjacent "$A$ $^{2}$" -> "$A^{2}$" and "$V$ $_{A}$" -> "$V_{A}$"
    final = re.sub(r"\$([^$]+)\$\s*\$(\^\{[^}]+\}|_\{[^}]+\})\$", r"$\1\2$", final)
    # Merge "$\bar{V}$ $A$" (where A was subscripted) handled above; tidy spaces inside "$ $"
    final = re.sub(r"\$\s+\$", " ", final)
    # Keep empty-math cleanup
    final = re.sub(r"\$\s*\$", "", final)

    # Check if there is still potentially corrupted/unresolved math
    corrupted, _reason = has_corrupted_math_text(final)
    nested_frac = has_nested_fraction(final)
    uncertain = corrupted or nested_frac or bool(re.search(r"[\u239b-\u23b3\uf000-\uf8ff]", final))
    return final.strip(), False, uncertain


def _is_candidate_fraction_bar(
    d: Dict[str, Any],
    page_rect: fitz.Rect,
    text_left_margin: float = 118.0,
) -> Optional[Tuple[float, float, float, float]]:
    r = d.get("rect")
    if r is None:
        return None
    x0, y0, x1, y1 = float(r.x0), float(r.y0), float(r.x1), float(r.y1)
    w = x1 - x0
    h = y1 - y0
    if not (5.0 <= w <= 260.0):
        return None
    # Stroked horizontal lines often report rect height 0.0 with their thickness in d["width"]!
    stroke_w = float(d.get("width") or 0.0)
    is_stroked_line = d.get("color") is not None and h <= 3.0 and (
        h >= 0.35 or (0.25 <= stroke_w <= 3.0)
    )
    is_filled_bar = d.get("fill") is not None and (0.35 <= h <= 3.0)
    if not (is_stroked_line or is_filled_bar):
        return None
    eff_h = max(h, stroke_w if is_stroked_line else h)
    # Skip header/footer areas
    if y0 < 65.0 or y1 > page_rect.height - 50.0:
        return None
    # Skip left question-label column table divider bars (e.g., x=72.5..116.8, h=0.48)
    if x1 <= text_left_margin and eff_h <= 0.65:
        return None
    # Expand zero-height centerline by half stroke width so numerator/denominator comparisons stay exact
    if h < eff_h:
        cy = (y0 + y1) / 2.0
        y0 = cy - eff_h / 2.0
        y1 = cy + eff_h / 2.0
    return (x0, y0, x1, y1)


def _extract_raw_atoms_from_page(page: fitz.Page) -> List[SpanAtom]:
    data = page.get_text("dict", sort=False)
    pr = page.rect
    atoms: List[SpanAtom] = []
    for block in data.get("blocks", []):
        if block.get("type") != 0:
            continue
        for ln in block.get("lines", []):
            # Skip rotated diagonal watermarks cleanly (normal text lines are horizontal)
            direction = ln.get("dir", (1.0, 0.0))
            if abs(float(direction[1])) > 0.15 or float(direction[0]) < 0.88:
                continue
            for sp in ln.get("spans", []):
                font = str(sp.get("font") or "")
                txt = decode_symbol_font_text(sp.get("text") or "", font).replace("\xa0", " ").replace("\u2008", " ")
                if not txt.strip():
                    continue
                bbox = tuple(float(v) for v in sp.get("bbox", (0, 0, 0, 0)))
                sz = float(sp.get("size") or 12.0)
                flags = int(sp.get("flags") or 0)
                # Filter out huge watermark overlays (e.g., Helvetica >= 18pt)
                if sz >= 18.0 and "helvetica" in font.lower() and not _is_math_font(font):
                    continue
                # Filter out bottom watermark footer strip below main page margin
                if bbox[1] > pr.height - 46.0 and "helvetica" in font.lower():
                    continue
                if _PAGE_NOISE_RE.match(txt.strip()):
                    continue
                # Split math-font spans that glue an inline operator + numerator (e.g., ' + 𝑑𝑦' with tall bbox)
                # so the numerator aligns cleanly above its own fraction bar!
                if _is_math_font(font) and re.search(r"^\s*[+\-−=,]\s+\S", txt) and len(txt.strip()) >= 3:
                    m_split = re.match(r"^(\s*[+\-−=,]\s+)(\S.*)$", txt)
                    if m_split:
                        p1, p2 = m_split.group(1), m_split.group(2)
                        total_len = max(1, len(txt))
                        frac = len(p1) / total_len
                        mid_x = bbox[0] + (bbox[2] - bbox[0]) * frac
                        # Use the vertical center of the span height clamped to font size for operator y
                        mid_y = (bbox[1] + bbox[3]) / 2.0
                        atoms.append(SpanAtom(
                            text=p1.strip(),
                            bbox=(bbox[0], mid_y - sz * 0.45, mid_x, mid_y + sz * 0.45),
                            size=sz, font=font, flags=flags,
                        ))
                        atoms.append(SpanAtom(
                            text=p2,
                            bbox=(mid_x, bbox[1], bbox[2], min(bbox[3], bbox[1] + sz * 1.15)),
                            size=sz, font=font, flags=flags,
                        ))
                        continue
                atoms.append(SpanAtom(text=txt, bbox=bbox, size=sz, font=font, flags=flags))
    return atoms


def _split_big_operator_atoms(atoms: List[SpanAtom]) -> List[SpanAtom]:
    """Ensure integral/sum/prod glyphs are isolated into their own SpanAtom for limit attachment."""
    out: List[SpanAtom] = []
    for a in atoms:
        if a.is_math_node:
            out.append(a)
            continue
        t = a.text
        if not any(op in t for op in _BIG_OPERATORS) or len(t.strip()) == 1:
            out.append(a)
            continue
        # Split proportionally by character width
        total_len = max(1, len(t))
        cw = a.width / total_len
        cur_start = 0
        for idx, ch in enumerate(t):
            if ch in _BIG_OPERATORS:
                if idx > cur_start:
                    seg = t[cur_start:idx]
                    if seg.strip():
                        out.append(SpanAtom(
                            text=seg,
                            bbox=(a.x0 + cur_start * cw, a.y0, a.x0 + idx * cw, a.y1),
                            size=a.size, font=a.font, flags=a.flags,
                        ))
                out.append(SpanAtom(
                    text=ch,
                    bbox=(a.x0 + idx * cw, a.y0, a.x0 + (idx + 1) * cw, a.y1),
                    size=a.size, font=a.font, flags=a.flags,
                ))
                cur_start = idx + 1
        if cur_start < len(t):
            seg = t[cur_start:]
            if seg.strip():
                out.append(SpanAtom(
                    text=seg,
                    bbox=(a.x0 + cur_start * cw, a.y0, a.x1, a.y1),
                    size=a.size, font=a.font, flags=a.flags,
                ))
    return out


def _resolve_fractions(atoms: List[SpanAtom], hbars: List[Tuple[float, float, float, float]]) -> List[SpanAtom]:
    """Resolve stacked fractions anchored to horizontal bars, smallest/innermost bars first.

    Uses neighbor-bar vertical clamping so stacked/nested fractions (e.g. (1 + s/ω0) / (s/ω0))
    never swallow atoms belonging to adjacent fraction levels or neighboring option rows.
    """
    if not hbars:
        return atoms
    # Sort shortest width first so nested inner fractions (e.g. s/ω0) resolve before outer bars
    bars_sorted = sorted(hbars, key=lambda b: (b[2] - b[0], b[1]))
    bar_consumed: List[bool] = [False] * len(bars_sorted)
    working = list(atoms)

    def _vertical_limits_for_bar(idx: int) -> Tuple[float, float]:
        bx0, by0, bx1, by1 = bars_sorted[idx]
        b_cy = (by0 + by1) / 2.0
        ceil_y = -1e9
        floor_y = 1e9
        for j, (ox0, oy0, ox1, oy1) in enumerate(bars_sorted):
            if j == idx or bar_consumed[j]:
                continue
            overlap_x = min(bx1, ox1) - max(bx0, ox0)
            if overlap_x <= 2.0:
                continue
            o_cy = (oy0 + oy1) / 2.0
            # Only clamp against still-unconsumed sibling bars of comparable/narrower width
            # (never clamp against an inner bar whose fraction node was already absorbed into working!)
            if (ox1 - ox0) <= (bx1 - bx0) + 4.0:
                if o_cy < b_cy - 3.0 and oy1 > ceil_y:
                    ceil_y = oy1
                elif o_cy > b_cy + 3.0 and oy0 < floor_y:
                    floor_y = oy0
        return ceil_y, floor_y

    for idx, (bx0, by0, bx1, by1) in enumerate(bars_sorted):
        b_cy = (by0 + by1) / 2.0
        b_w = bx1 - bx0
        ceil_y, floor_y = _vertical_limits_for_bar(idx)
        num_atoms: List[SpanAtom] = []
        den_atoms: List[SpanAtom] = []

        for a in working:
            if a.consumed:
                continue
            if not a.is_math_node and a.x1 < bx0 - 2.0:
                continue
            if not a.is_math_node and a.x0 > bx1 + 2.0:
                continue
            if not a.is_math_node and a.text.strip() in ("+", "-", "−", "=", "×", "⋅", "·", ","):
                if a.x0 < bx0 + 1.0 or a.x1 > bx1 - 1.0:
                    continue
            if not (bx0 - 3.0 <= a.cx <= bx1 + 3.0):
                continue
            if a.width > b_w + 26.0 and not a.is_math_node:
                continue

            if a.cy < b_cy and by0 - a.y0 <= 38.0 and a.y1 <= by1 + 6.0 and (a.is_math_node or a.cy > ceil_y):
                if not a.is_math_node and a.text.strip() in ("∞",) and a.cx < bx0 - 1.0:
                    continue
                if a.is_math_node and (a.y1 - by1) > (by0 - a.y0) * 0.6:
                    continue
                num_atoms.append(a)
            elif a.cy > b_cy and a.y0 - by1 <= 18.0 and a.y1 - by1 <= 42.0 and (a.is_math_node or a.cy < floor_y):
                if not a.is_math_node and a.text.strip() in _BIG_OPERATORS:
                    continue
                if a.is_math_node and (by0 - a.y0) > (a.y1 - by1) * 0.6:
                    continue
                den_atoms.append(a)

        if not num_atoms or not den_atoms:
            continue

        num_latex = _atoms_to_inline_latex(num_atoms)
        den_latex = _atoms_to_inline_latex(den_atoms)
        if not num_latex or not den_latex:
            continue

        union = (bx0, by0, bx1, by1)
        for a in num_atoms + den_atoms:
            a.consumed = True
            union = _union_rect(union, a.bbox)
        bar_consumed[idx] = True

        node = SpanAtom(
            text="",
            bbox=union,
            size=12.0,
            font="MATH_NODE",
            flags=0,
            is_math_node=True,
            latex=rf"\frac{{{num_latex}}}{{{den_latex}}}",
            is_display_candidate=True,
        )
        working.append(node)

    return [a for a in working if not a.consumed]


def _resolve_big_operators(atoms: List[SpanAtom]) -> List[SpanAtom]:
    """Attach upper/lower limits to ∫, ∑, ∏, ∮ operators using geometry."""
    working = list(atoms)
    ops = [a for a in working if not a.is_math_node and a.text.strip() in _BIG_OPERATORS]
    ops.sort(key=lambda a: (a.y0, a.x0))

    for op in ops:
        if op.consumed:
            continue
        op_cmd = _UNICODE_TO_LATEX.get(op.text.strip(), op.text.strip()).strip()
        upper_atoms: List[SpanAtom] = []
        lower_atoms: List[SpanAtom] = []

        for a in working:
            if a is op or a.consumed or a.is_math_node:
                continue
            t = a.text.strip()
            if not t:
                continue
            # Limit glyphs are smaller than the operator (or <= 12.5pt) and sit directly above/below/upper-right
            if a.size > max(op.size * 0.90, 12.5):
                continue
            # Horizontal band around the operator
            if not (op.x0 - 12.0 <= a.cx <= op.x1 + 14.0):
                continue
            # Upper limit (above operator center, within 32pt)
            if a.cy < op.cy - 4.0 and (op.y0 - a.y0) <= 28.0 and a.y1 <= op.cy + 4.0:
                upper_atoms.append(a)
            # Lower limit (below operator center, within 32pt)
            elif a.cy > op.cy + 6.0 and (a.y1 - op.y1) <= 30.0 and a.y0 >= op.cy - 2.0:
                lower_atoms.append(a)

        # Only build a node when limits actually exist (or keep operator as display node if huge)
        if upper_atoms or lower_atoms:
            low_ltx = _atoms_to_inline_latex(lower_atoms) if lower_atoms else ""
            up_ltx = _atoms_to_inline_latex(upper_atoms) if upper_atoms else ""
            latex = op_cmd
            if low_ltx:
                latex += f"_{{{low_ltx}}}"
            if up_ltx:
                latex += f"^{{{up_ltx}}}"
            union = op.bbox
            op.consumed = True
            for a in upper_atoms + lower_atoms:
                a.consumed = True
                union = _union_rect(union, a.bbox)
            working.append(SpanAtom(
                text="",
                bbox=union,
                size=op.size,
                font="MATH_NODE",
                flags=0,
                is_math_node=True,
                latex=latex,
                is_display_candidate=True,
            ))
        elif op.size >= 14.0:
            op.consumed = True
            working.append(SpanAtom(
                text="",
                bbox=op.bbox,
                size=op.size,
                font="MATH_NODE",
                flags=0,
                is_math_node=True,
                latex=op_cmd,
                is_display_candidate=True,
            ))

    return [a for a in working if not a.consumed]


def _group_atoms_into_rows(atoms: List[SpanAtom]) -> List[Tuple[List[SpanAtom], Tuple[float, float, float, float]]]:
    """Cluster atoms and resolved MathNodes into horizontal reading rows."""
    if not atoms:
        return []
    # Sort by vertical center first, then x0. Process MathNodes + normal atoms together so
    # an inline fraction bar aligns cleanly with adjacent "×", "∫", "dx", or "(A)" label!
    sorted_atoms = sorted(atoms, key=lambda a: (a.cy, a.x0))
    rows: List[Tuple[List[SpanAtom], Tuple[float, float, float, float]]] = []

    for a in sorted_atoms:
        placed = False
        best_idx = -1
        best_dy = 999.0
        for idx, (r_atoms, r_bbox) in enumerate(rows):
            r_cy = (r_bbox[1] + r_bbox[3]) / 2.0
            dy = abs(a.cy - r_cy)
            has_node = a.is_math_node or any(x.is_math_node for x in r_atoms)
            # Generous Y tolerance when a fraction/integral node is involved,
            # tight tolerance for ordinary stacked prose lines!
            tol = 16.0 if has_node else 6.5
            # Check vertical overlap directly for tall fraction/integral nodes
            v_overlap = min(a.y1, r_bbox[3]) - max(a.y0, r_bbox[1])
            if (dy <= tol or (has_node and v_overlap >= 4.0)) and dy < best_dy:
                # Guard: never merge two stacked normal prose lines (both non-math-node with gap)
                if not has_node and v_overlap < 3.0 and dy > 5.0:
                    continue
                # Guard: never merge a wide prose line into another prose line via a tall inline fraction node
                if not a.is_math_node and len(re.findall(r"\b[A-Za-z]{3,}\b", a.text)) >= 2:
                    if dy > 7.5:
                        continue
                # Guard: never merge an isolated prose line whose Y overlaps only outer padding of a tall integral
                if not a.is_math_node and not _is_pure_math_span(a) and any(x.is_math_node for x in r_atoms):
                    if dy > 9.5 and not re.match(r"^\(?[A-Ea-e]\)?[\.\)]?$", a.text.strip()):
                        continue
                best_dy = dy
                best_idx = idx
        if best_idx >= 0:
            r_atoms, r_bbox = rows[best_idx]
            r_atoms.append(a)
            rows[best_idx] = (r_atoms, _union_rect(r_bbox, a.bbox))
            placed = True
        if not placed:
            rows.append(([a], a.bbox))

    rows.sort(key=lambda pair: (pair[1][1], pair[1][0]))
    return rows


def extract_math_aware_lines_from_page(
    page: fitz.Page,
    page_num: int,
) -> List[Tuple[str, Tuple[float, float, float, float], bool]]:
    """Extract page lines with 2D fractions/integrals/sub/superscripts reconstructed into LaTeX.

    Returns list of (text_with_latex, bbox, has_uncertain_math).
    """
    atoms = _extract_raw_atoms_from_page(page)
    if not atoms:
        return []
    atoms = _split_big_operator_atoms(atoms)

    # Detect thin horizontal fraction bars from page drawings
    hbars: List[Tuple[float, float, float, float]] = []
    for d in page.get_drawings() or []:
        bar = _is_candidate_fraction_bar(d, page.rect)
        if bar is not None:
            hbars.append(bar)

    # 1. Resolve stacked fractions (innermost first)
    atoms = _resolve_fractions(atoms, hbars)
    # 2. Resolve big operators with limits (∫, ∑, ∏, ∮)
    atoms = _resolve_big_operators(atoms)
    # 3. Cluster into horizontal reading rows
    rows = _group_atoms_into_rows(atoms)

    out_lines: List[Tuple[str, Tuple[float, float, float, float], bool]] = []
    for r_atoms, r_bbox in rows:
        txt, _is_disp, uncertain = _format_mixed_row_to_text_and_math(r_atoms)
        if txt:
            out_lines.append((txt, r_bbox, uncertain))

    # Merge bare left-margin question labels ("Q.15", "Q.65") with their adjacent right-hand stem line
    q_label_only = re.compile(r"^\s*Q(?:uestion)?\.?\s*\d{1,3}\s*[\.\)\:]?\s*$", re.IGNORECASE)
    # Merge bare option labels ("(A)", "(B)", "(C)", "(D)") with their adjacent right-hand equation/option line
    opt_label_only = re.compile(r"^\s*(?:\([A-Ea-e]\)|[A-Ea-e][\.\)])\s*$")
    merge_map: Dict[int, int] = {}
    right_consumed: set = set()
    for idx, (txt, bbox, unc) in enumerate(out_lines):
        if idx in right_consumed:
            continue
        is_q_lbl = bool(q_label_only.match(txt) and bbox[0] < 130.0)
        is_opt_lbl = bool(opt_label_only.match(txt) and bbox[0] < 130.0)
        if is_q_lbl or is_opt_lbl:
            tol_y = 22.0 if is_opt_lbl else 11.0
            best_j = None
            best_dy = 999.0
            for j, (ctxt, cbbox, _cunc) in enumerate(out_lines):
                if j == idx or j in right_consumed or j in merge_map:
                    continue
                if cbbox[0] >= bbox[2] - 4.0 and not q_label_only.match(ctxt) and not opt_label_only.match(ctxt):
                    c_cy = (cbbox[1] + cbbox[3]) / 2.0
                    l_cy = (bbox[1] + bbox[3]) / 2.0
                    dy = abs(c_cy - l_cy)
                    if dy <= tol_y and dy < best_dy:
                        best_dy = dy
                        best_j = j
            if best_j is not None:
                merge_map[idx] = best_j
                right_consumed.add(best_j)

    final_lines: List[Tuple[str, Tuple[float, float, float, float], bool]] = []
    for idx, (txt, bbox, unc) in enumerate(out_lines):
        if idx in right_consumed:
            continue
        if idx in merge_map:
            ctxt, cbbox, cunc = out_lines[merge_map[idx]]
            # Option labels with display math become inline math: "(A) $\frac{Qq}{4\pi\epsilon R}$"
            if opt_label_only.match(txt) and ctxt.startswith("$$") and ctxt.endswith("$$"):
                ctxt = "$" + ctxt[2:-2].strip() + "$"
            final_lines.append((
                f"{txt.strip()} {ctxt.strip()}".strip(),
                (bbox[0], min(bbox[1], cbbox[1]), cbbox[2], max(bbox[3], cbbox[3])),
                unc or cunc,
            ))
        else:
            final_lines.append((txt, bbox, unc))

    final_lines.sort(key=lambda item: (item[1][1], item[1][0]))
    return final_lines


# ---------------------------------------------------------------------------
# Word OMML (Office Math Markup Language: m:oMath / m:oMathPara) -> LaTeX
# ---------------------------------------------------------------------------

_M_NS = "{http://schemas.openxmlformats.org/officeDocument/2006/math}"


def _m_tag(local: str) -> str:
    return f"{_M_NS}{local}"


def _omml_child_text(elem) -> str:
    out: List[str] = []
    for t in elem.iter(_m_tag("t")):
        if t.text:
            out.append(_text_to_latex_tokens(t.text))
    return "".join(out).strip()


def _omml_node_to_latex(node) -> str:
    if node is None:
        return ""
    tag = node.tag
    if tag == _m_tag("oMathPara"):
        return " ".join(_omml_node_to_latex(ch) for ch in node if ch.tag == _m_tag("oMath")).strip()
    if tag == _m_tag("oMath"):
        return "".join(_omml_node_to_latex(ch) for ch in node).strip()
    if tag == _m_tag("r"):
        return _omml_child_text(node)
    if tag == _m_tag("e"):
        return "".join(_omml_node_to_latex(ch) for ch in node).strip()
    if tag == _m_tag("f"):
        num = _omml_node_to_latex(node.find(_m_tag("num")))
        den = _omml_node_to_latex(node.find(_m_tag("den")))
        return rf"\frac{{{num}}}{{{den}}}"
    if tag in (_m_tag("num"), _m_tag("den"), _m_tag("sub"), _m_tag("sup"), _m_tag("deg"), _m_tag("lim")):
        return "".join(_omml_node_to_latex(ch) for ch in node).strip()
    if tag == _m_tag("sSup"):
        base = _omml_node_to_latex(node.find(_m_tag("e")))
        sup = _omml_node_to_latex(node.find(_m_tag("sup")))
        return f"{{{base}}}^{{{sup}}}"
    if tag == _m_tag("sSub"):
        base = _omml_node_to_latex(node.find(_m_tag("e")))
        sub = _omml_node_to_latex(node.find(_m_tag("sub")))
        return f"{{{base}}}_{{{sub}}}"
    if tag == _m_tag("sSubSup"):
        base = _omml_node_to_latex(node.find(_m_tag("e")))
        sub = _omml_node_to_latex(node.find(_m_tag("sub")))
        sup = _omml_node_to_latex(node.find(_m_tag("sup")))
        return f"{{{base}}}_{{{sub}}}^{{{sup}}}"
    if tag == _m_tag("rad"):
        deg = _omml_node_to_latex(node.find(_m_tag("deg")))
        e = _omml_node_to_latex(node.find(_m_tag("e")))
        if deg:
            return rf"\sqrt[{deg}]{{{e}}}"
        return rf"\sqrt{{{e}}}"
    if tag == _m_tag("nary"):
        pr = node.find(_m_tag("naryPr"))
        chr_val = "∫"
        if pr is not None:
            chr_el = pr.find(_m_tag("chr"))
            if chr_el is not None:
                chr_val = chr_el.get(_m_tag("val")) or "∫"
        op = _UNICODE_TO_LATEX.get(chr_val, r"\int").strip()
        sub = _omml_node_to_latex(node.find(_m_tag("sub")))
        sup = _omml_node_to_latex(node.find(_m_tag("sup")))
        e = _omml_node_to_latex(node.find(_m_tag("e")))
        res = op
        if sub:
            res += f"_{{{sub}}}"
        if sup:
            res += f"^{{{sup}}}"
        if e:
            res += f" {e}"
        return res
    if tag == _m_tag("d"):
        pr = node.find(_m_tag("dPr"))
        beg = "("
        end = ")"
        if pr is not None:
            b_el = pr.find(_m_tag("begChr"))
            e_el = pr.find(_m_tag("endChr"))
            if b_el is not None:
                beg = b_el.get(_m_tag("val")) or "("
            if e_el is not None:
                end = e_el.get(_m_tag("val")) or ")"
        inner = ", ".join(_omml_node_to_latex(ch) for ch in node.findall(_m_tag("e")))
        beg_ltx = r"\{" if beg == "{" else (beg if beg else ".")
        end_ltx = r"\}" if end == "}" else (end if end else ".")
        return rf"\left{beg_ltx} {inner} \right{end_ltx}"
    if tag == _m_tag("acc"):
        pr = node.find(_m_tag("accPr"))
        acc_ch = "\u0302"
        if pr is not None:
            c_el = pr.find(_m_tag("chr"))
            if c_el is not None:
                acc_ch = c_el.get(_m_tag("val")) or "\u0302"
        cmd = _COMBINING_TO_LATEX.get(acc_ch, "hat")
        e = _omml_node_to_latex(node.find(_m_tag("e")))
        return rf"\{cmd}{{{e}}}"
    if tag == _m_tag("bar"):
        e = _omml_node_to_latex(node.find(_m_tag("e")))
        return rf"\overline{{{e}}}"
    if tag == _m_tag("m"):
        rows_ltx = []
        for mr in node.findall(_m_tag("mr")):
            cells = [_omml_node_to_latex(e) for e in mr.findall(_m_tag("e"))]
            rows_ltx.append(" & ".join(cells))
        return r"\begin{bmatrix}" + r" \\ ".join(rows_ltx) + r"\end{bmatrix}"
    if tag == _m_tag("func"):
        fname = _omml_node_to_latex(node.find(_m_tag("fName")))
        e = _omml_node_to_latex(node.find(_m_tag("e")))
        return rf"\{fname}({e})" if fname in ("sin", "cos", "tan", "log", "ln", "exp", "lim") else f"{fname}({e})"
    # Generic fallback: recurse into children
    return "".join(_omml_node_to_latex(ch) for ch in node).strip()


def extract_docx_paragraph_with_math(p_elem) -> str:
    """Extract paragraph text preserving Word OMML equations (as $...$ / $$...$$) and sup/sub runs."""
    w_ns = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
    parts: List[str] = []

    for child in p_elem:
        if child.tag == _m_tag("oMathPara"):
            ltx = _omml_node_to_latex(child)
            if ltx:
                parts.append(f"$${ltx}$$")
        elif child.tag == _m_tag("oMath"):
            ltx = _omml_node_to_latex(child)
            if ltx:
                parts.append(f"${ltx}$")
        elif child.tag == f"{w_ns}r":
            txt = "".join((t.text or "") for t in child.findall(f".//{w_ns}t"))
            if not txt:
                continue
            va_el = child.find(f"{w_ns}rPr/{w_ns}vertAlign")
            va = va_el.get(f"{w_ns}val") if va_el is not None else None
            if va == "superscript":
                parts.append(f"$^{{{_text_to_latex_tokens(txt)}}}$")
            elif va == "subscript":
                parts.append(f"$_{{{_text_to_latex_tokens(txt)}}}$")
            else:
                parts.append(txt)
        elif child.tag == f"{w_ns}hyperlink":
            txt = "".join((t.text or "") for t in child.findall(f".//{w_ns}t"))
            if txt:
                parts.append(txt)

    text = "".join(parts).replace("\xa0", " ").strip()
    # Merge adjacent base + sup/sub e.g. "x$^{2}$" -> "$x^{2}$"
    text = re.sub(r"([A-Za-z0-9])\$\^\{([^}]+)\}\$", r"$\1^{\2}$", text)
    text = re.sub(r"([A-Za-z0-9])\$_\{([^}]+)\}\$", r"$\1_{\2}$", text)
    text = re.sub(r"\$([^$]+)\$\s*\$(\^\{[^}]+\}|_\{[^}]+\})\$", r"$\1\2$", text)
    return normalize_math_unicode(text)


# ---------------------------------------------------------------------------
# Excel / Plain Unicode Math Normalizer (preserves existing $...$ / \[...\])
# ---------------------------------------------------------------------------

def normalize_plain_or_excel_math(text: str) -> str:
    """Preserve existing LaTeX delimiters while converting bare Unicode super/subscripts & math chars."""
    if not text:
        return ""
    s = normalize_math_unicode(text)
    # If already contains explicit LaTeX delimiters, leave untouched
    if re.search(r"(\$\$[\s\S]+?\$\$|\\\[[\s\S]+?\\\]|\\\([\s\S]+?\\\)|\$[^$]+\$)", s):
        return s

    # Convert consecutive Unicode superscript chars like x²⁰²⁶ -> $x^{2026}$
    sup_chars = "".join(re.escape(k) for k in _SUP_MAP.keys())
    sub_chars = "".join(re.escape(k) for k in _SUB_MAP.keys())

    def _repl_sup(m: re.Match) -> str:
        base = m.group(1)
        exp = "".join(_SUP_MAP[c] for c in m.group(2))
        return f"${base}^{{{exp}}}$"

    def _repl_sub(m: re.Match) -> str:
        base = m.group(1)
        sub = "".join(_SUB_MAP[c] for c in m.group(2))
        return f"${base}_{{{sub}}}$"

    s = re.sub(rf"([A-Za-z0-9\)])([{sup_chars}]+)", _repl_sup, s)
    s = re.sub(rf"([A-Za-z0-9\)])([{sub_chars}]+)", _repl_sub, s)
    return s

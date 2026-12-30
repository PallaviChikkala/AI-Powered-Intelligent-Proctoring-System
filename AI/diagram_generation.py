"""Programmatic technical diagram generator for AI-generated assessment questions.

Detects when a question requires a visual diagram (electrical circuits, digital logic gates,
physics free-body / ray diagrams, mathematics graphs / geometry, CS flowcharts / trees) and
renders crisp, accurately labeled PNG diagrams using Matplotlib (Agg backend).
"""

from __future__ import annotations

import base64
import io
import math
import re
from typing import Any, Dict, List, Optional, Tuple

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Arc, Circle, FancyArrowPatch, FancyBboxPatch, Polygon, Rectangle
import numpy as np


# Keyword groups for determining whether a question genuinely needs a technical diagram.
CIRCUIT_PATTERNS = re.compile(
    r"\b(circuit|resistor|resistance|equivalent resistance|r_?eq|ohm|Ω|capacitor|capacitance|inductor|inductance|"
    r"rlc|rc circuit|rl circuit|kirchhoff|kvl|kcl|thevenin|norton|wheatstone|voltage divider|current divider|"
    r"terminal[s]?\s*a\s*[-–&]?\s*b|battery|voltage source|mesh analysis|nodal analysis)\b",
    re.IGNORECASE,
)

LOGIC_GATE_PATTERNS = re.compile(
    r"\b(logic gate|truth table|boolean circuit|combinational|and gate|or gate|nand|nor|xor|xnor|not gate|"
    r"inverter|multiplexer|half adder|full adder|digital logic|logic diagram)\b",
    re.IGNORECASE,
)

CIRCUIT_CALC_HINT = re.compile(
    r"(\d+(?:\.\d+)?\s*(?:kΩ|MΩ|Ω|kohm|ohm[s]?|V|volt[s]?|A|mA|amp[s]?)|"
    r"terminal[s]?\s*a\s*[-–&]?\s*b|equivalent resistance|r_?eq|series[- ]parallel|"
    r"diagram below|circuit below|shown in the figure|figure below|refer to the diagram|schematic)",
    re.IGNORECASE,
)

TREE_VISUAL_SKIP = re.compile(
    r"\b(how many|maximum possible number|minimum possible|minimum number of nodes|"
    r"levels?,\s*numbered\s*0|height\s*(?:=|h\s*=)|four levels|five levels|"
    r"can fit within|difference between the maximum)\b",
    re.IGNORECASE,
)

FREE_BODY_PATTERNS = re.compile(
    r"\b(free[- ]?body|inclined plane|incline|friction|normal force|tension|pulley|block of mass|"
    r"force diagram|newton'?s law|resolved component|slope angle|θ|theta)\b",
    re.IGNORECASE,
)

OPTICS_PATTERNS = re.compile(
    r"\b(ray diagram|convex lens|concave lens|convex mirror|concave mirror|focal length|principal axis|"
    r"refraction|optics|lens formula|mirror formula|object distance|image distance|magnifying)\b",
    re.IGNORECASE,
)

MATH_GRAPH_PATTERNS = re.compile(
    r"\b(parabola|quadratic|y\s*=|f\(x\)\s*=|plot|graph of|sine wave|cosine|sin\(|cos\(|"
    r"exponential curve|slope of the line|intercept|coordinate plane|cartesian|curve shown)\b",
    re.IGNORECASE,
)

GEOMETRY_PATTERNS = re.compile(
    r"\b(right[- ]?angled?\s+triangle|hypotenuse|pythagor|trigonometr|triangle abc|circle of radius|"
    r"chord|tangent to a circle|arc length|sector area|geometric figure|polygon|angle of elevation)\b",
    re.IGNORECASE,
)

TREE_PATTERNS = re.compile(
    r"\b(binary search tree|binary tree|bst|avl tree|heap tree|tree traversal|in-order|pre-order|post-order|"
    r"red-black tree|b-tree|trie|decision tree|spanning tree)\b",
    re.IGNORECASE,
)

FLOWCHART_PATTERNS = re.compile(
    r"\b(flowchart|architecture diagram|block diagram|system architecture|pipeline diagram|data flow|"
    r"microservices architecture|load balancer|client[- ]server|workflow diagram|state machine|dfa|nfa)\b",
    re.IGNORECASE,
)

GENERIC_VISUAL_HINT = re.compile(
    r"\b(diagram below|shown in the figure|figure below|refer to the diagram|circuit below|"
    r"graph below|flowchart below|illustrated below|schematic)\b",
    re.IGNORECASE,
)


def classify_diagram_type(question_text: str, subject: str = "", topic: str = "") -> Optional[str]:
    """Return a diagram category string if the question genuinely requires a visual, else None."""
    combined = f"{question_text or ''} {subject or ''} {topic or ''}".strip()
    q_only = (question_text or "").strip()

    # Check specific question text first so we don't attach unnecessary/misleading diagrams to plain conceptual questions.
    if LOGIC_GATE_PATTERNS.search(q_only) and not re.search(r"\bflip[- ]?flops?\b", q_only, re.IGNORECASE):
        return "logic_gate"
    if CIRCUIT_PATTERNS.search(q_only) and CIRCUIT_CALC_HINT.search(q_only):
        return "circuit"
    if FREE_BODY_PATTERNS.search(q_only):
        return "free_body"
    if OPTICS_PATTERNS.search(q_only):
        return "optics"
    if GEOMETRY_PATTERNS.search(q_only):
        return "geometry"
    if MATH_GRAPH_PATTERNS.search(q_only):
        return "math_graph"
    if TREE_PATTERNS.search(q_only) and not TREE_VISUAL_SKIP.search(q_only):
        return "binary_tree"
    if FLOWCHART_PATTERNS.search(q_only):
        return "flowchart"

    # If the question explicitly refers to a figure/diagram, fall back to subject/topic classification.
    if GENERIC_VISUAL_HINT.search(q_only):
        if LOGIC_GATE_PATTERNS.search(combined):
            return "logic_gate"
        if CIRCUIT_PATTERNS.search(combined):
            return "circuit"
        if FREE_BODY_PATTERNS.search(combined):
            return "free_body"
        if OPTICS_PATTERNS.search(combined):
            return "optics"
        if GEOMETRY_PATTERNS.search(combined):
            return "geometry"
        if MATH_GRAPH_PATTERNS.search(combined):
            return "math_graph"
        if TREE_PATTERNS.search(combined):
            return "binary_tree"
        if FLOWCHART_PATTERNS.search(combined):
            return "flowchart"
        return "flowchart"

    return None


def _fig_to_base64_png(fig: plt.Figure, dpi: int = 160) -> bytes:
    buf = io.BytesIO()
    fig.savefig(buf, format="png", dpi=dpi, bbox_inches="tight", facecolor="white", pad_inches=0.25)
    plt.close(fig)
    return buf.getvalue()


def _draw_resistor(ax: plt.Axes, x1: float, y1: float, x2: float, y2: float, label: str = "") -> None:
    """Draw a clean zigzag resistor between (x1, y1) and (x2, y2)."""
    dx, dy = x2 - x1, y2 - y1
    length = math.hypot(dx, dy)
    if length == 0:
        return
    ux, uy = dx / length, dy / length
    nx, ny = -uy, ux

    lead = 0.25 * length
    body = 0.50 * length
    n_peaks = 6
    amp = min(0.22, 0.14 * length)

    xs = [x1, x1 + ux * lead]
    ys = [y1, y1 + uy * lead]
    for i in range(n_peaks):
        frac = lead + body * (i + 0.5) / n_peaks
        sign = 1 if i % 2 == 0 else -1
        xs.append(x1 + ux * frac + nx * amp * sign)
        ys.append(y1 + uy * frac + ny * amp * sign)
    xs.extend([x1 + ux * (lead + body), x2])
    ys.extend([y1 + uy * (lead + body), y2])

    ax.plot(xs, ys, color="#1e293b", lw=2.2, solid_joinstyle="round")
    if label:
        mx, my = (x1 + x2) / 2, (y1 + y2) / 2
        offset = 0.42 if abs(dx) >= abs(dy) else 0.48
        if abs(dx) >= abs(dy):
            ax.text(mx, my + offset, label, ha="center", va="bottom", fontsize=10, fontweight="bold", color="#0f172a")
        else:
            ax.text(mx + offset, my, label, ha="left", va="center", fontsize=10, fontweight="bold", color="#0f172a")


def _extract_values(text: str, pattern: str, default: List[str]) -> List[str]:
    matches = re.findall(pattern, text or "", flags=re.IGNORECASE)
    cleaned = [re.sub(r"\s+", " ", m).strip() for m in matches if m.strip()]
    return cleaned if cleaned else default


def _render_circuit(text: str) -> Tuple[bytes, str]:
    resistors = _extract_values(
        text,
        r"(\d+(?:\.\d+)?\s*(?:kΩ|MΩ|Ω|kohm|ohm[s]?))",
        ["R1 = 10 Ω", "R2 = 20 Ω", "R3 = 20 Ω"],
    )
    voltages = _extract_values(text, r"(\d+(?:\.\d+)?\s*(?:V|volt[s]?))", ["12 V"])
    r_labels = [
        lbl if lbl.upper().startswith("R") else f"R{i + 1} = {lbl.replace('ohms', 'Ω').replace('ohm', 'Ω')}"
        for i, lbl in enumerate(resistors[:3])
    ]
    while len(r_labels) < 3:
        r_labels.append(f"R{len(r_labels) + 1}")
    v_label = voltages[0].replace("volts", "V").replace("volt", "V")
    is_parallel = "parallel" in (text or "").lower()

    fig, ax = plt.subplots(figsize=(7.8, 4.2))
    ax.set_xlim(-0.9, 8.6)
    ax.set_ylim(-0.7, 4.1)
    ax.set_aspect("equal")
    ax.axis("off")

    if is_parallel and len(resistors) >= 2:
        ax.set_title("Parallel Resistor Circuit Diagram", fontsize=12, fontweight="bold", color="#0f172a", pad=10)
        # Main rails
        ax.plot([0.5, 0.5], [0.5, 3.0], color="#1e293b", lw=2.2)
        ax.plot([0.5, 6.2], [3.0, 3.0], color="#1e293b", lw=2.2)
        ax.plot([0.5, 6.2], [0.5, 0.5], color="#1e293b", lw=2.2)
        # Voltage source on left
        ax.add_patch(Circle((0.5, 1.75), 0.48, facecolor="#eff6ff", edgecolor="#1d4ed8", lw=2.2, zorder=3))
        ax.text(0.5, 1.90, "+", ha="center", va="center", fontsize=12, fontweight="bold", color="#1d4ed8")
        ax.text(0.5, 1.56, "−", ha="center", va="center", fontsize=12, fontweight="bold", color="#1d4ed8")
        ax.text(-0.2, 1.75, v_label, ha="right", va="center", fontsize=10, fontweight="bold", color="#1d4ed8")

        branch_xs = [2.6, 4.4, 6.2][: max(2, min(3, len(resistors)))]
        for bx, rlbl in zip(branch_xs, r_labels):
            _draw_resistor(ax, bx, 3.0, bx, 0.5, rlbl)
            ax.plot(bx, 3.0, "o", color="#1e293b", ms=4.5)
            ax.plot(bx, 0.5, "o", color="#1e293b", ms=4.5)
        ax.text(branch_xs[0] - 0.1, 3.22, "A", ha="center", fontsize=10, fontweight="bold", color="#b91c1c")
        ax.text(branch_xs[0] - 0.1, 0.18, "B", ha="center", fontsize=10, fontweight="bold", color="#b91c1c")
    else:
        ax.set_title("Series-Parallel Equivalent Circuit Diagram", fontsize=12, fontweight="bold", color="#0f172a", pad=10)
        # Left voltage source
        ax.plot([0.6, 0.6], [0.5, 1.25], color="#1e293b", lw=2.2)
        ax.plot([0.6, 0.6], [2.25, 3.0], color="#1e293b", lw=2.2)
        ax.add_patch(Circle((0.6, 1.75), 0.5, facecolor="#eff6ff", edgecolor="#1d4ed8", lw=2.2, zorder=3))
        ax.text(0.6, 1.92, "+", ha="center", va="center", fontsize=12, fontweight="bold", color="#1d4ed8")
        ax.text(0.6, 1.56, "−", ha="center", va="center", fontsize=12, fontweight="bold", color="#1d4ed8")
        ax.text(-0.1, 1.75, v_label, ha="right", va="center", fontsize=10, fontweight="bold", color="#1d4ed8")
        # Top wire + R1
        ax.plot([0.6, 1.2], [3.0, 3.0], color="#1e293b", lw=2.2)
        _draw_resistor(ax, 1.2, 3.0, 3.4, 3.0, r_labels[0])
        ax.plot([3.4, 6.7], [3.0, 3.0], color="#1e293b", lw=2.2)
        # Parallel branches R2 and R3 (spaced generously so R2 label never overlaps R3 zigzag)
        _draw_resistor(ax, 4.2, 3.0, 4.2, 0.5, r_labels[1])
        _draw_resistor(ax, 6.7, 3.0, 6.7, 0.5, r_labels[2])
        # Bottom return wire
        ax.plot([0.6, 6.7], [0.5, 0.5], color="#1e293b", lw=2.2)
        # Terminals A & B markers
        ax.plot([1.0, 1.0], [3.0, 3.0], "o", color="#b91c1c", ms=6)
        ax.plot([1.0, 1.0], [0.5, 0.5], "o", color="#b91c1c", ms=6)
        ax.text(1.0, 3.24, "A", ha="center", fontsize=10, fontweight="bold", color="#b91c1c")
        ax.text(1.0, 0.16, "B", ha="center", fontsize=10, fontweight="bold", color="#b91c1c")
        # Node dots
        for nx, ny in ((4.2, 3.0), (4.2, 0.5), (6.7, 3.0), (6.7, 0.5)):
            ax.plot(nx, ny, "o", color="#1e293b", ms=4.5)

    return _fig_to_base64_png(fig), "Circuit diagram with labeled components and terminals"


def _render_logic_gate(text: str) -> Tuple[bytes, str]:
    upper = (text or "").upper()
    if "XNOR" in upper:
        gate = "XNOR"
    elif "XOR" in upper:
        gate = "XOR"
    elif "NAND" in upper:
        gate = "NAND"
    elif "NOR" in upper:
        gate = "NOR"
    elif "NOT" in upper or "INVERTER" in upper:
        gate = "NOT"
    elif " OR " in f" {upper} " or "OR GATE" in upper:
        gate = "OR"
    else:
        gate = "AND"

    fig, ax = plt.subplots(figsize=(6.4, 3.4))
    ax.set_xlim(0, 6.4)
    ax.set_ylim(0, 3.4)
    ax.set_aspect("equal")
    ax.axis("off")
    ax.set_title(f"{gate} Logic Gate Diagram", fontsize=12, fontweight="bold", color="#0f172a", pad=8)

    if gate == "NOT":
        ax.plot([1.0, 2.3], [1.7, 1.7], color="#1e293b", lw=2.4)
        ax.add_patch(Polygon([(2.3, 0.9), (2.3, 2.5), (3.85, 1.7)], closed=True, facecolor="#eff6ff", edgecolor="#1e293b", lw=2.4))
        ax.add_patch(Circle((4.0, 1.7), 0.14, facecolor="white", edgecolor="#1e293b", lw=2.2))
        ax.plot([4.14, 5.4], [1.7, 1.7], color="#1e293b", lw=2.4)
        ax.text(0.85, 1.7, "A", ha="right", va="center", fontsize=12, fontweight="bold", color="#1d4ed8")
        ax.text(5.55, 1.7, "Y = A'", ha="left", va="center", fontsize=11, fontweight="bold", color="#047857")
    else:
        ax.plot([0.9, 2.25], [2.15, 2.15], color="#1e293b", lw=2.4)
        ax.plot([0.9, 2.25], [1.25, 1.25], color="#1e293b", lw=2.4)
        ax.text(0.75, 2.15, "A", ha="right", va="center", fontsize=12, fontweight="bold", color="#1d4ed8")
        ax.text(0.75, 1.25, "B", ha="right", va="center", fontsize=12, fontweight="bold", color="#1d4ed8")

        if gate in ("AND", "NAND"):
            t = np.linspace(-math.pi / 2, math.pi / 2, 60)
            arc_x = 3.2 + 0.9 * np.cos(t)
            arc_y = 1.7 + 0.8 * np.sin(t)
            poly_pts = [(2.2, 0.9), (3.2, 0.9)] + list(zip(arc_x, arc_y)) + [(3.2, 2.5), (2.2, 2.5)]
            ax.add_patch(Polygon(poly_pts, closed=True, facecolor="#eff6ff", edgecolor="#1e293b", lw=2.4))
            out_x = 4.1
        else:
            t = np.linspace(0, 1, 60)
            top_x = 2.1 + 2.0 * t
            top_y = 2.5 - 0.8 * (t ** 1.8)
            bot_x = 2.1 + 2.0 * t[::-1]
            bot_y = 0.9 + 0.8 * (t[::-1] ** 1.8)
            back_t = np.linspace(-1, 1, 30)
            back_x = 2.1 + 0.35 * (1 - back_t ** 2)
            back_y = 1.7 - 0.8 * back_t
            pts = list(zip(top_x, top_y)) + list(zip(bot_x, bot_y)) + list(zip(back_x, back_y))
            ax.add_patch(Polygon(pts, closed=True, facecolor="#eff6ff", edgecolor="#1e293b", lw=2.4))
            if gate in ("XOR", "XNOR"):
                ax.plot(back_x - 0.22, back_y, color="#1e293b", lw=2.2)
            out_x = 4.1

        if gate in ("NAND", "NOR", "XNOR"):
            ax.add_patch(Circle((out_x + 0.14, 1.7), 0.14, facecolor="white", edgecolor="#1e293b", lw=2.2))
            ax.plot([out_x + 0.28, 5.5], [1.7, 1.7], color="#1e293b", lw=2.4)
        else:
            ax.plot([out_x, 5.5], [1.7, 1.7], color="#1e293b", lw=2.4)

        expr_map = {
            "AND": "Y = A · B",
            "OR": "Y = A + B",
            "NAND": "Y = (A · B)'",
            "NOR": "Y = (A + B)'",
            "XOR": "Y = A ⊕ B",
            "XNOR": "Y = (A ⊕ B)'",
        }
        ax.text(3.05, 1.7, gate, ha="center", va="center", fontsize=10, fontweight="bold", color="#1e293b")
        ax.text(5.6, 1.7, expr_map[gate], ha="left", va="center", fontsize=10, fontweight="bold", color="#047857")

    return _fig_to_base64_png(fig), f"{gate} logic gate schematic"


def _render_free_body(text: str) -> Tuple[bytes, str]:
    mass_vals = _extract_values(text, r"(\d+(?:\.\d+)?\s*kg)", ["m"])
    angle_vals = _extract_values(text, r"(\d+(?:\.\d+)?\s*(?:°|deg(?:rees)?))", ["θ = 30°"])
    mass_lbl = mass_vals[0]
    angle_lbl = angle_vals[0].replace("degrees", "°").replace("deg", "°")
    is_incline = "inclin" in (text or "").lower() or "slope" in (text or "").lower()

    fig, ax = plt.subplots(figsize=(6.8, 4.3))
    ax.set_aspect("equal")
    ax.axis("off")

    if is_incline:
        ax.set_xlim(-0.5, 6.8)
        ax.set_ylim(-0.6, 4.6)
        ax.set_title("Free-Body Diagram on Inclined Plane", fontsize=12, fontweight="bold", color="#0f172a")
        # Ramp triangle
        ax.add_patch(Polygon([(0.4, 0.3), (5.8, 0.3), (5.8, 3.4)], closed=True, facecolor="#f1f5f9", edgecolor="#334155", lw=2.2))
        ax.add_patch(Arc((0.4, 0.3), 1.8, 1.8, angle=0, theta1=0, theta2=30, color="#0f172a", lw=1.6))
        ax.text(1.5, 0.55, angle_lbl, fontsize=10, fontweight="bold", color="#0f172a")

        # Rotated block center
        ang = math.radians(30)
        cx, cy = 3.2, 0.3 + (3.2 - 0.4) * math.tan(ang) + 0.46
        bw, bh = 1.1, 0.8
        corners = []
        for dx, dy in [(-bw / 2, -bh / 2), (bw / 2, -bh / 2), (bw / 2, bh / 2), (-bw / 2, bh / 2)]:
            rx = dx * math.cos(ang) - dy * math.sin(ang) + cx
            ry = dx * math.sin(ang) + dy * math.cos(ang) + cy
            corners.append((rx, ry))
        ax.add_patch(Polygon(corners, closed=True, facecolor="#dbeafe", edgecolor="#1d4ed8", lw=2.2, zorder=3))
        ax.text(cx, cy, mass_lbl, ha="center", va="center", fontsize=10, fontweight="bold", color="#1e3a8a", zorder=4)

        # Weight mg (straight down)
        ax.annotate("", xy=(cx, cy - 1.55), xytext=(cx, cy), arrowprops=dict(arrowstyle="-|>", color="#dc2626", lw=2.4))
        ax.text(cx + 0.14, cy - 1.45, "mg", fontsize=10, fontweight="bold", color="#dc2626")
        # Normal force N
        nx, ny = -math.sin(ang), math.cos(ang)
        ax.annotate("", xy=(cx + 1.35 * nx, cy + 1.35 * ny), xytext=(cx, cy), arrowprops=dict(arrowstyle="-|>", color="#059669", lw=2.4))
        ax.text(cx + 1.45 * nx, cy + 1.45 * ny, "N", fontsize=10, fontweight="bold", color="#059669")
        # Friction f up the plane
        fx, fy = math.cos(ang), math.sin(ang)
        ax.annotate("", xy=(cx + 1.35 * fx, cy + 1.35 * fy), xytext=(cx, cy), arrowprops=dict(arrowstyle="-|>", color="#d97706", lw=2.4))
        ax.text(cx + 1.45 * fx, cy + 1.45 * fy, "f (friction)", fontsize=9.5, fontweight="bold", color="#b45309")
    else:
        ax.set_xlim(0, 6.4)
        ax.set_ylim(0, 4.4)
        ax.set_title("Free-Body Force Diagram", fontsize=12, fontweight="bold", color="#0f172a")
        ax.plot([0.5, 5.9], [1.4, 1.4], color="#334155", lw=2.5)
        ax.add_patch(Rectangle((2.5, 1.4), 1.4, 1.1, facecolor="#dbeafe", edgecolor="#1d4ed8", lw=2.2, zorder=3))
        ax.text(3.2, 1.95, mass_lbl, ha="center", va="center", fontsize=11, fontweight="bold", color="#1e3a8a", zorder=4)
        ax.annotate("", xy=(3.2, 3.65), xytext=(3.2, 2.5), arrowprops=dict(arrowstyle="-|>", color="#059669", lw=2.4))
        ax.text(3.32, 3.45, "N (Normal)", fontsize=10, fontweight="bold", color="#059669")
        ax.annotate("", xy=(3.2, 0.35), xytext=(3.2, 1.4), arrowprops=dict(arrowstyle="-|>", color="#dc2626", lw=2.4))
        ax.text(3.32, 0.45, "mg (Weight)", fontsize=10, fontweight="bold", color="#dc2626")
        ax.annotate("", xy=(5.2, 1.95), xytext=(3.9, 1.95), arrowprops=dict(arrowstyle="-|>", color="#1d4ed8", lw=2.4))
        ax.text(4.65, 2.15, "F (Applied)", ha="center", fontsize=10, fontweight="bold", color="#1d4ed8")
        ax.annotate("", xy=(1.2, 1.95), xytext=(2.5, 1.95), arrowprops=dict(arrowstyle="-|>", color="#d97706", lw=2.4))
        ax.text(1.85, 2.15, "f (Friction)", ha="center", fontsize=10, fontweight="bold", color="#b45309")

    return _fig_to_base64_png(fig), "Physics free-body diagram"


def _render_optics(text: str) -> Tuple[bytes, str]:
    is_concave_lens = "concave lens" in (text or "").lower() or "diverg" in (text or "").lower()
    focal_vals = _extract_values(text, r"(\d+(?:\.\d+)?\s*cm)", ["f"])
    f_lbl = f"f = {focal_vals[0]}" if focal_vals[0] != "f" else "f"

    fig, ax = plt.subplots(figsize=(7.4, 3.8))
    ax.set_xlim(-5.2, 5.2)
    ax.set_ylim(-2.2, 2.2)
    ax.axis("off")
    title = "Concave (Diverging) Lens Ray Diagram" if is_concave_lens else "Convex (Converging) Lens Ray Diagram"
    ax.set_title(title, fontsize=12, fontweight="bold", color="#0f172a")

    # Principal axis
    ax.plot([-5.0, 5.0], [0, 0], color="#475569", lw=1.4, ls="--")
    # Lens body
    if is_concave_lens:
        ax.plot([0, 0], [-1.7, 1.7], color="#0284c7", lw=2.5)
        ax.plot([-0.25, 0.25], [1.7, 1.7], color="#0284c7", lw=2.5)
        ax.plot([-0.25, 0.25], [-1.7, -1.7], color="#0284c7", lw=2.5)
    else:
        ax.annotate("", xy=(0, 1.85), xytext=(0, -1.85), arrowprops=dict(arrowstyle="<->", color="#0284c7", lw=2.8))

    for x, lbl in [(-3.6, "2F"), (-1.8, "F"), (0, "O"), (1.8, "F'"), (3.6, "2F'")]:
        ax.plot(x, 0, "o", color="#0f172a", ms=4.5)
        ax.text(x, -0.28, lbl, ha="center", va="top", fontsize=9.5, fontweight="bold", color="#0f172a")

    # Object arrow at x=-3.0
    ax.annotate("", xy=(-3.0, 1.1), xytext=(-3.0, 0), arrowprops=dict(arrowstyle="-|>", color="#1d4ed8", lw=2.6))
    ax.text(-3.0, 1.25, "Object", ha="center", fontsize=9, fontweight="bold", color="#1d4ed8")

    # Ray 1: parallel to axis
    ax.plot([-3.0, 0], [1.1, 1.1], color="#dc2626", lw=1.8)
    if is_concave_lens:
        ax.plot([0, 3.8], [1.1, 3.42], color="#dc2626", lw=1.8)
        ax.plot([-1.8, 0], [0, 1.1], color="#dc2626", lw=1.3, ls=":")
    else:
        # Image at 1/v = 1/1.8 - 1/3.0 -> v = 4.5, h_i = -1.1 * (4.5/3.0) = -1.65
        ax.plot([0, 4.5], [1.1, -1.65], color="#dc2626", lw=1.8)
        ax.plot([-3.0, 4.5], [1.1, -1.65], color="#059669", lw=1.8)
        ax.annotate("", xy=(4.5, -1.65), xytext=(4.5, 0), arrowprops=dict(arrowstyle="-|>", color="#7c3aed", lw=2.6))
        ax.text(4.5, -1.9, "Image", ha="center", fontsize=9, fontweight="bold", color="#7c3aed")

    ax.text(1.8, 0.35, f_lbl, ha="center", fontsize=9.5, fontweight="bold", color="#0f172a")
    return _fig_to_base64_png(fig), title


def _render_math_graph(text: str) -> Tuple[bytes, str]:
    lower = (text or "").lower()
    fig, ax = plt.subplots(figsize=(6.8, 4.2))
    ax.grid(True, linestyle="--", alpha=0.45)
    ax.axhline(0, color="#0f172a", lw=1.2)
    ax.axvline(0, color="#0f172a", lw=1.2)

    if "sin" in lower:
        x = np.linspace(-2 * np.pi, 2 * np.pi, 400)
        y = np.sin(x)
        ax.plot(x, y, color="#1d4ed8", lw=2.4, label="y = sin(x)")
        ax.set_title("Graph of y = sin(x)", fontsize=12, fontweight="bold")
        caption = "Sine wave plot"
    elif "cos" in lower:
        x = np.linspace(-2 * np.pi, 2 * np.pi, 400)
        y = np.cos(x)
        ax.plot(x, y, color="#059669", lw=2.4, label="y = cos(x)")
        ax.set_title("Graph of y = cos(x)", fontsize=12, fontweight="bold")
        caption = "Cosine wave plot"
    elif "exp" in lower or "e^" in lower:
        x = np.linspace(-3, 2.5, 300)
        y = np.exp(x)
        ax.plot(x, y, color="#7c3aed", lw=2.4, label="y = e^x")
        ax.set_title("Exponential Curve y = e^x", fontsize=12, fontweight="bold")
        caption = "Exponential curve"
    else:
        x = np.linspace(-4, 4, 300)
        y = x ** 2 - 4
        ax.plot(x, y, color="#1d4ed8", lw=2.4, label="y = x² - 4")
        ax.plot([-2, 2, 0], [0, 0, -4], "o", color="#dc2626", ms=6)
        ax.annotate("(-2, 0)", (-2, 0), textcoords="offset points", xytext=(-18, 8), fontsize=9)
        ax.annotate("(2, 0)", (2, 0), textcoords="offset points", xytext=(6, 8), fontsize=9)
        ax.annotate("(0, -4)", (0, -4), textcoords="offset points", xytext=(8, -4), fontsize=9)
        ax.set_title("Quadratic Function Graph", fontsize=12, fontweight="bold")
        caption = "Quadratic parabola plot"

    ax.set_xlabel("x", fontsize=10, fontweight="bold")
    ax.set_ylabel("y", fontsize=10, fontweight="bold")
    ax.legend(loc="upper right", fontsize=9.5)
    return _fig_to_base64_png(fig), caption


def _render_geometry(text: str) -> Tuple[bytes, str]:
    lower = (text or "").lower()
    fig, ax = plt.subplots(figsize=(6.0, 4.2))
    ax.set_aspect("equal")
    ax.axis("off")

    if "circle" in lower or "radius" in lower or "chord" in lower or "tangent" in lower:
        ax.set_xlim(-2.6, 2.6)
        ax.set_ylim(-2.4, 2.4)
        ax.set_title("Circle Geometry Figure", fontsize=12, fontweight="bold", color="#0f172a")
        ax.add_patch(Circle((0, 0), 1.7, facecolor="#eff6ff", edgecolor="#1d4ed8", lw=2.4))
        ax.plot(0, 0, "o", color="#0f172a", ms=5)
        ax.text(-0.18, -0.22, "O", fontsize=10, fontweight="bold")
        ax.plot([0, 1.7], [0, 0], color="#dc2626", lw=2.2)
        ax.text(0.85, 0.14, "r", ha="center", fontsize=11, fontweight="bold", color="#dc2626")
        if "tangent" in lower:
            ax.plot([1.7, 1.7], [-2.0, 2.0], color="#059669", lw=2.2)
            ax.text(1.85, 1.2, "Tangent", fontsize=9.5, fontweight="bold", color="#059669")
        return _fig_to_base64_png(fig), "Circle geometry diagram"

    ax.set_xlim(-0.6, 5.2)
    ax.set_ylim(-0.6, 3.8)
    ax.set_title("Right-Angled Triangle ABC", fontsize=12, fontweight="bold", color="#0f172a")
    ax.add_patch(Polygon([(0, 0), (4.0, 0), (0, 3.0)], closed=True, facecolor="#eff6ff", edgecolor="#1d4ed8", lw=2.4))
    ax.add_patch(Rectangle((0, 0), 0.35, 0.35, facecolor="none", edgecolor="#0f172a", lw=1.6))
    ax.text(-0.22, -0.22, "B", fontsize=11, fontweight="bold")
    ax.text(4.15, -0.15, "C", fontsize=11, fontweight="bold")
    ax.text(-0.22, 3.12, "A", fontsize=11, fontweight="bold")
    ax.text(2.0, -0.35, "Base (a)", ha="center", fontsize=10, fontweight="bold", color="#334155")
    ax.text(-0.35, 1.5, "Height (b)", ha="right", va="center", rotation=90, fontsize=10, fontweight="bold", color="#334155")
    ax.text(2.25, 1.85, "Hypotenuse (c)", ha="center", fontsize=10, fontweight="bold", color="#b91c1c", rotation=-37)
    return _fig_to_base64_png(fig), "Right-angled triangle figure"


def _render_binary_tree(text: str) -> Tuple[bytes, str]:
    nums = re.findall(r"\b\d{1,3}\b", text or "")
    labels = nums[:7] if len(nums) >= 3 else ["50", "30", "70", "20", "40", "60", "80"]
    while len(labels) < 7:
        labels.append(str((len(labels) + 1) * 10))

    coords = {
        0: (4.0, 3.4),
        1: (2.0, 2.1),
        2: (6.0, 2.1),
        3: (1.0, 0.8),
        4: (3.0, 0.8),
        5: (5.0, 0.8),
        6: (7.0, 0.8),
    }
    edges = [(0, 1), (0, 2), (1, 3), (1, 4), (2, 5), (2, 6)]

    fig, ax = plt.subplots(figsize=(7.0, 4.0))
    ax.set_xlim(0.2, 7.8)
    ax.set_ylim(0.1, 4.2)
    ax.set_aspect("equal")
    ax.axis("off")
    ax.set_title("Binary Tree / BST Structure", fontsize=12, fontweight="bold", color="#0f172a")

    for u, v in edges:
        ax.plot([coords[u][0], coords[v][0]], [coords[u][1], coords[v][1]], color="#475569", lw=2.0, zorder=1)
    for i, lbl in enumerate(labels[:7]):
        x, y = coords[i]
        ax.add_patch(Circle((x, y), 0.42, facecolor="#dbeafe", edgecolor="#1d4ed8", lw=2.2, zorder=2))
        ax.text(x, y, str(lbl), ha="center", va="center", fontsize=11, fontweight="bold", color="#0f172a", zorder=3)

    return _fig_to_base64_png(fig), "Binary tree node diagram"


def _render_flowchart(text: str) -> Tuple[bytes, str]:
    lower = (text or "").lower()
    if "load balancer" in lower or "microservice" in lower or "architecture" in lower:
        steps = ["Client", "API Gateway /\nLoad Balancer", "Application\nServices", "Database &\nCache"]
        title = "System Architecture Diagram"
    else:
        steps = ["Start /\nInput", "Process &\nValidate", "Decision /\nEvaluate", "Output /\nResult"]
        title = "Process Flowchart"

    fig, ax = plt.subplots(figsize=(8.0, 2.8))
    ax.set_xlim(0, 8.8)
    ax.set_ylim(0, 2.8)
    ax.axis("off")
    ax.set_title(title, fontsize=12, fontweight="bold", color="#0f172a", pad=6)

    box_w, box_h = 1.65, 1.15
    y0 = 0.8
    xs = [0.35, 2.5, 4.65, 6.8]
    colors = ["#dbeafe", "#e0e7ff", "#fef3c7", "#dcfce7"]
    borders = ["#1d4ed8", "#4338ca", "#d97706", "#15803d"]

    for i, (x, label) in enumerate(zip(xs, steps)):
        ax.add_patch(FancyBboxPatch((x, y0), box_w, box_h, boxstyle="round,pad=0.06,rounding_size=0.14",
                                    facecolor=colors[i], edgecolor=borders[i], lw=2.0))
        ax.text(x + box_w / 2, y0 + box_h / 2, label, ha="center", va="center",
                fontsize=9.5, fontweight="bold", color="#0f172a")
        if i < len(xs) - 1:
            ax.add_patch(FancyArrowPatch((x + box_w + 0.08, y0 + box_h / 2), (xs[i + 1] - 0.08, y0 + box_h / 2),
                                         arrowstyle="-|>", mutation_scale=15, lw=2.0, color="#334155"))

    return _fig_to_base64_png(fig), title


RENDERERS = {
    "circuit": _render_circuit,
    "logic_gate": _render_logic_gate,
    "free_body": _render_free_body,
    "optics": _render_optics,
    "math_graph": _render_math_graph,
    "geometry": _render_geometry,
    "binary_tree": _render_binary_tree,
    "flowchart": _render_flowchart,
}


def generate_diagram_for_question(
    question_text: str,
    subject: str = "",
    topic: str = "",
    force: bool = False,
) -> Optional[Dict[str, Any]]:
    """Return diagram metadata + base64 PNG bytes if required (or forced), else None."""
    diagram_type = classify_diagram_type(question_text, subject, topic)
    if diagram_type is None:
        if not force:
            return None
        diagram_type = "flowchart"

    renderer = RENDERERS.get(diagram_type, _render_flowchart)
    png_bytes, caption = renderer(question_text)
    return {
        "diagramType": diagram_type,
        "caption": caption,
        "filename": f"ai_{diagram_type}.png",
        "mimeType": "image/png",
        "base64": base64.b64encode(png_bytes).decode("ascii"),
    }

"""Concept-grounded placement examination question synthesizer for Mode B.

Treats the uploaded study material strictly as an internal knowledge source.
Never quotes, names, or asks students to consult the uploaded document, and
scales actual cognitive complexity across EASY, MEDIUM, HARD, and MIXED.
"""

from __future__ import annotations

import logging
import math
import re
from collections import Counter
from typing import Any, Dict, List, Optional, Sequence, Tuple

from AI.question_quality import (
    JUNK_OPTION_WORDS,
    are_questions_concept_duplicates,
    validate_generated_question,
)

logger = logging.getLogger("uniproctor.placement_synthesizer")


def _rotate_options(opts: List[Tuple[str, bool]], seed: int) -> List[Dict[str, Any]]:
    """Deterministically shuffle options across A/B/C/D so the right answer isn't always A."""
    n = len(opts)
    shift = seed % n
    ordered = opts[shift:] + opts[:shift]
    # Also swap adjacent pair on odd seeds for variety
    if n == 4 and seed % 2 == 1:
        ordered = [ordered[1], ordered[0], ordered[3], ordered[2]]
    labels = ["A", "B", "C", "D"]
    return [
        {
            "optionLabel": labels[i],
            "optionText": ordered[i][0],
            "isCorrect": bool(ordered[i][1]),
            "sortOrder": i,
        }
        for i in range(n)
    ]


def _make_mcq(
    *,
    subject: str,
    topic: str,
    difficulty: str,
    marks: int,
    question_text: str,
    correct: str,
    distractors: Sequence[str],
    explanation: str,
    seed: int,
) -> Dict[str, Any]:
    opts = [(correct, True)] + [(d, False) for d in list(distractors)[:3]]
    return {
        "subject": subject,
        "topic": topic,
        "difficulty": difficulty,
        "questionType": "MCQ",
        "questionText": question_text,
        "explanation": explanation,
        "marks": marks,
        "options": _rotate_options(opts, seed),
    }


def _make_checkboxes(
    *,
    subject: str,
    topic: str,
    difficulty: str,
    marks: int,
    question_text: str,
    correct_items: Sequence[str],
    distractors: Sequence[str],
    explanation: str,
    seed: int,
) -> Dict[str, Any]:
    opts = [(c, True) for c in correct_items] + [(d, False) for d in distractors]
    return {
        "subject": subject,
        "topic": topic,
        "difficulty": difficulty,
        "questionType": "CHECKBOXES",
        "questionText": question_text,
        "explanation": explanation,
        "marks": marks,
        "options": _rotate_options(opts[:4], seed),
    }


def _make_tf(
    *,
    subject: str,
    topic: str,
    difficulty: str,
    marks: int,
    statement: str,
    answer: bool,
    explanation: str,
) -> Dict[str, Any]:
    return {
        "subject": subject,
        "topic": topic,
        "difficulty": difficulty,
        "questionType": "TRUE_FALSE",
        "questionText": statement,
        "explanation": explanation,
        "marks": marks,
        "correctBooleanAnswer": answer,
        "options": [
            {"optionLabel": "True", "optionText": "True", "isCorrect": answer, "sortOrder": 0},
            {"optionLabel": "False", "optionText": "False", "isCorrect": not answer, "sortOrder": 1},
        ],
    }


def _make_subjective(
    *,
    subject: str,
    topic: str,
    difficulty: str,
    q_type: str,
    marks: int,
    question_text: str,
    expected_answer: str,
    rubric: str,
    keywords: str,
) -> Dict[str, Any]:
    eff_marks = max(marks, 4) if q_type == "PARAGRAPH" else marks
    return {
        "subject": subject,
        "topic": topic,
        "difficulty": difficulty,
        "questionType": q_type,
        "questionText": question_text,
        "explanation": f"Key concepts expected: {keywords}.",
        "marks": eff_marks,
        "expectedAnswer": expected_answer,
        "markingRubric": rubric,
        "keywords": keywords,
        "options": [],
    }


def _detect_tree_concepts(text: str) -> Dict[str, bool]:
    low = text.lower()
    return {
        "trees": ("subtree" in low and "root" in low) or ("binary tree" in low),
        "degree": "indegree" in low or "outdegree" in low or "degree of the node" in low,
        "attributes": any(k in low for k in ("leaf", "internal node", "siblings", "ancestor", "descendent", "descendant")),
        "level_height": "level" in low and "height" in low,
        "parenthetical": "parenthetical" in low or bool(re.search(r"[A-Z]\s*\([A-Z]", text)),
        "binary": "binary tree" in low,
        "height_bounds": "maximum height" in low or "minimum height" in low or "maximum number of nodes" in low or "minimum nodes" in low,
        "balance": "balance factor" in low or "balanced binary tree" in low,
        "complete": "complete tree" in low or "nearly complete" in low,
        "traversal": "preorder" in low or "inorder" in low or "postorder" in low or "breadth-first" in low or "depth-first" in low,
        "expression": "expression tree" in low or ("infix" in low and "postfix" in low and "prefix" in low),
    }


def _build_tree_candidate_bank(
    text: str,
    subject: str,
    topic: str,
    marks: int,
) -> Dict[str, List[Dict[str, Any]]]:
    """Generate rich, mathematically verified Trees questions grounded strictly in concepts found in the document."""
    flags = _detect_tree_concepts(text)
    if not flags["trees"]:
        return {"EASY": [], "MEDIUM": [], "HARD": []}

    eff_topic = topic or "Trees"
    easy: List[Dict[str, Any]] = []
    medium: List[Dict[str, Any]] = []
    hard: List[Dict[str, Any]] = []

    # ───────────────────────── EASY (Foundational) ─────────────────────────
    if flags["binary"]:
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=1,
            question_text="What is the maximum number of children (outdegree) that any node can have in a binary tree?",
            correct="2",
            distractors=["1", "3", "Unlimited"],
            explanation="By definition, each node in a binary tree has at most two subtrees (left and right), so its maximum outdegree is 2.",
        ))
        easy.append(_make_tf(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks,
            statement="In a binary tree, every subtree of a node is itself a binary tree.",
            answer=True,
            explanation="A binary tree is defined recursively: its left and right subtrees are each binary trees (possibly null).",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=2,
            question_text="What is a binary tree containing zero nodes called?",
            correct="Null (empty) tree",
            distractors=["Degenerate tree", "Balanced tree", "Complete tree"],
            explanation="A tree with no nodes is defined as a null (or empty) tree.",
        ))

    if flags["degree"]:
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=3,
            question_text="What is the indegree of the root node in a non-empty tree?",
            correct="0",
            distractors=["1", "2", "Equal to the number of children"],
            explanation="The root has no predecessor, so its indegree is always 0, whereas every other node has an indegree of exactly 1.",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=4,
            question_text="Which property identifies a leaf node in a directed tree?",
            correct="Outdegree of 0",
            distractors=["Indegree of 0", "Degree of 0 in every non-empty tree", "Level equal to 0"],
            explanation="A leaf node has no successor nodes, meaning its outdegree is 0.",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=5,
            question_text="How is the total degree of a node in a tree defined?",
            correct="Sum of its indegree and outdegree",
            distractors=["Difference between its outdegree and indegree", "Maximum of its indegree and outdegree", "Distance from the root node"],
            explanation="The degree of a node equals its total number of associated branches, i.e., indegree + outdegree.",
        ))
        easy.append(_make_tf(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks,
            statement="In a non-empty tree, every non-root node has an indegree of exactly 1.",
            answer=True,
            explanation="Every node except the root has exactly one parent (predecessor), so its indegree is 1.",
        ))

    if flags["attributes"]:
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=6,
            question_text="Two or more nodes in a tree that share the same immediate parent are called:",
            correct="Siblings",
            distractors=["Ancestors", "Descendants", "Internal nodes"],
            explanation="Nodes with the same parent are defined as siblings and always reside at the same level.",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=7,
            question_text="What is the level of the root node in a standard tree?",
            correct="Level 0",
            distractors=["Level 1", "Level -1", "Equal to the height of the tree"],
            explanation="The level of a node is its distance from the root; since the root has distance 0 from itself, it is at level 0.",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=8,
            question_text="Which term describes a node that is neither the root nor a leaf?",
            correct="Internal node",
            distractors=["Null node", "Sibling node", "Terminal node"],
            explanation="An internal node lies in the middle portion of a tree, having both a parent and at least one child.",
        ))
        easy.append(_make_checkboxes(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=1,
            question_text="Which of the following statements about tree node relationships are TRUE? (Select all that apply.)",
            correct_items=[
                "A leaf node has no child nodes",
                "All siblings lie at the same level in a tree",
            ],
            distractors=[
                "All nodes at the same level must be siblings",
                "The root node always has an indegree of 1",
            ],
            explanation="Leaves have no successors and siblings always share the same level. However, nodes at the same level can have different parents, and the root has indegree 0.",
        ))
        easy.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="EASY", q_type="SHORT_ANSWER", marks=marks,
            question_text="Define an ancestor and a descendant of a node in a rooted tree.",
            expected_answer="An ancestor of a node is any node lying on the path from the root to that node. A descendant is any node lying on a path below that node toward a leaf.",
            rubric="Award half marks for accurately defining ancestor (path from root to node) and half marks for descendant (path below node toward leaves).",
            keywords="ancestor, descendant, path, root, leaf",
        ))
        easy.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="EASY", q_type="PARAGRAPH", marks=marks,
            question_text="Explain the fundamental components and node classifications of a rooted tree, including root, leaf, internal node, parent, child, and siblings.",
            expected_answer="A rooted tree consists of a finite set of nodes connected by directed branches. The root has indegree 0. Non-root nodes have indegree 1. Leaves have outdegree 0 (no children), while internal nodes are neither root nor leaf. Parents have at least one child; children share a predecessor; siblings share the same parent.",
            rubric="Evaluate clear definitions of nodes/branches, root (indegree 0), leaf (outdegree 0), internal node, parent/child, and siblings.",
            keywords="nodes, branches, root, leaf, internal node, parent, child, siblings",
        ))

    if flags["traversal"]:
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=9,
            question_text="Which data structure is primarily used to implement a breadth-first (level-order) traversal of a binary tree?",
            correct="Queue",
            distractors=["Stack", "Heap", "Hash table"],
            explanation="Breadth-first traversal processes nodes level by level using a FIFO queue, whereas depth-first traversal uses a stack.",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=10,
            question_text="Which visiting order corresponds to an inorder traversal of a binary tree?",
            correct="Left subtree, Root, Right subtree (LNR)",
            distractors=[
                "Root, Left subtree, Right subtree (NLR)",
                "Left subtree, Right subtree, Root (LRN)",
                "Root, Right subtree, Left subtree (NRL)",
            ],
            explanation="Inorder traversal processes the left subtree first, then the root node, and finally the right subtree (LNR).",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=11,
            question_text="Which data structure supports iterative depth-first traversal of a binary tree?",
            correct="Stack",
            distractors=["Queue", "Circular linked list", "Adjacency matrix"],
            explanation="Depth-first traversals explore down a branch before backtracking, which matches LIFO stack behavior.",
        ))
        easy.append(_make_checkboxes(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=2,
            question_text="Which of the following are standard depth-first traversals of a binary tree? (Select all that apply.)",
            correct_items=["Preorder (NLR)", "Inorder (LNR)", "Postorder (LRN)"],
            distractors=["Level-order (BFS)"],
            explanation="Preorder, inorder, and postorder are the three standard depth-first traversals; level-order is a breadth-first traversal.",
        ))

    if flags["expression"]:
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=12,
            question_text="In a binary expression tree, what type of token is stored at every leaf node?",
            correct="An operand",
            distractors=["A binary operator", "A parenthesis", "A traversal pointer"],
            explanation="In an expression tree, operands occupy leaf nodes while operators occupy the root and internal nodes.",
        ))
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=13,
            question_text="Which traversal of an expression tree produces the postfix (Reverse Polish) form of the expression?",
            correct="Postorder traversal",
            distractors=["Preorder traversal", "Inorder traversal", "Breadth-first traversal"],
            explanation="Postorder (LRN) visits both operand subtrees before their operator root, yielding the postfix expression.",
        ))

    if flags["balance"]:
        easy.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=14,
            question_text="What values can the balance factor of a node take in a balanced binary tree?",
            correct="-1, 0, or +1",
            distractors=["0 or 1 only", "-2, -1, 0, +1, or +2", "Any non-negative integer"],
            explanation="A binary tree is balanced when every node's balance factor (HL - HR) is -1, 0, or +1.",
        ))

    if flags["parenthetical"]:
        easy.append(_make_checkboxes(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=3,
            question_text="Which of the following are standard user representations for general trees? (Select all that apply.)",
            correct_items=["Organization chart (general tree diagram)", "Indented list (goes-into list)", "Parenthetical listing"],
            distractors=["Adjacency heap table"],
            explanation="The three standard user representations of trees are organization chart format, indented list, and parenthetical listing.",
        ))

    # ───────────────────────── MEDIUM (Placement) ─────────────────────────
    if flags["binary"] and flags["height_bounds"]:
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=1,
            question_text="A binary tree has four levels, numbered 0 through 3, with the root at level 0. What is the maximum possible number of nodes?",
            correct="15",
            distractors=["7", "16", "31"],
            explanation="With 4 levels (level 0 has 1 node, level 1 has 2, level 2 has 4, level 3 has 8), the maximum total number of nodes is 1 + 2 + 4 + 8 = 2^4 - 1 = 15.",
        ))
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=2,
            question_text="A binary tree stores 12 nodes with the root at level 0. What is the minimum number of levels required to hold all 12 nodes?",
            correct="4",
            distractors=["3", "5", "12"],
            explanation="3 levels (0..2) hold at most 2^3 - 1 = 7 nodes, which is insufficient. 4 levels (0..3) hold up to 2^4 - 1 = 15 >= 12 nodes, so at least 4 levels are required.",
        ))
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=3,
            question_text="A binary tree has 7 nodes and height H = 7 (counting levels). Which structural property must this tree exhibit?",
            correct="It is skewed (every non-leaf node has exactly one child)",
            distractors=["It is a complete binary tree", "It is a balanced binary tree", "It has 4 leaf nodes"],
            explanation="When height equals the node count (H_max = N), there is exactly one node per level, forming a skewed tree with only 1 leaf.",
        ))
        medium.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", q_type="SHORT_ANSWER", marks=marks,
            question_text="A binary tree stores 10 nodes. Taking height as the number of nodes along the longest root-to-leaf path, state both the minimum height and maximum height possible for this tree.",
            expected_answer="Minimum height = 4 (since ceil(log2(10 + 1)) = 4; 3 levels hold at most 7 nodes while 4 hold up to 15). Maximum height = 10 (a skewed tree with one node per level).",
            rubric="Award half marks for H_min = 4 with formula/reasoning and half marks for H_max = 10.",
            keywords="minimum height, maximum height, 4, 10, skewed",
        ))
        medium.append(_make_tf(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks,
            statement="For a binary tree with five levels (numbered 0 through 4, with the root at level 0, so edge-based height is 4 edges), the minimum number of nodes it must contain is 5 (forming a single chain).",
            answer=True,
            explanation="To reach 5 distinct levels (0 through 4, i.e., height = 4 edges from root to deepest leaf), there must be at least one node per level, giving a minimum of 5 nodes arranged as a single chain.",
        ))

    if flags["degree"] and flags["attributes"]:
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=4,
            question_text="A node in a non-empty general tree has an indegree of 1 and an outdegree of 4. What is its total degree and node classification?",
            correct="Degree 5; internal node",
            distractors=["Degree 4; root node", "Degree 5; leaf node", "Degree 3; internal node"],
            explanation="Total degree = indegree + outdegree = 1 + 4 = 5. Because it has both a parent (indegree 1) and children (outdegree > 0), it is an internal node.",
        ))
        medium.append(_make_checkboxes(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=5,
            question_text="Consider a tree whose root is at level 0. If nodes D and G are both at level 2, where D's parent is B and G's parent is F, which statements are TRUE? (Select all that apply.)",
            correct_items=[
                "D and G are at the same distance from the root",
                "D and G are not siblings",
                "B and F lie at level 1",
            ],
            distractors=["D and G must share the same subtree root other than the tree root"],
            explanation="Level 2 nodes have distance 2 from the root and their parents lie at level 1. Because D and G have different parents (B vs F), they are not siblings.",
        ))

    if flags["parenthetical"]:
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=6,
            question_text="A general tree is written in parenthetical notation as A (B (C D) E F (G H I)). Which nodes are the children of node F?",
            correct="G, H, and I",
            distractors=["B, E, and F", "C and D", "E, G, H, and I"],
            explanation="In parenthetical notation, the group immediately inside parentheses following a node lists its children. Thus F's children are G, H, and I.",
        ))
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=7,
            question_text="In the tree represented by A (B (C D) E F (G H I)), how many leaf nodes exist?",
            correct="6",
            distractors=["3", "5", "9"],
            explanation="Nodes with no child list in parentheses are leaves: C, D, E, G, H, and I — a total of 6 leaf nodes.",
        ))

    if flags["balance"]:
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=8,
            question_text="At the root of a binary tree, the left subtree has height 4 and the right subtree has height 2. What is its balance factor (HL - HR), and is the root balanced?",
            correct="Balance factor = +2; NOT balanced",
            distractors=[
                "Balance factor = -2; balanced",
                "Balance factor = +2; balanced",
                "Balance factor = +1; balanced",
            ],
            explanation="B = HL - HR = 4 - 2 = +2. Because +2 is outside {-1, 0, +1}, the tree is not balanced at the root.",
        ))
        medium.append(_make_tf(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks,
            statement="If the root of a binary tree has a balance factor of 0, the entire binary tree is guaranteed to be balanced.",
            answer=False,
            explanation="For a binary tree to be balanced, every node (including all nodes inside both subtrees) must have a balance factor in {-1, 0, +1}, not just the root.",
        ))

    if flags["traversal"]:
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=9,
            question_text="For a binary tree with root A, left child B (having left child D and right child E), and right child C, what is the preorder (NLR) traversal sequence?",
            correct="A B D E C",
            distractors=["D B E A C", "D E B C A", "A B C D E"],
            explanation="Preorder visits Root -> Left subtree -> Right subtree: A, then subtree B (B, D, E), then C, producing A B D E C.",
        ))
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=10,
            question_text="A binary tree has root A, left child B (children D, E), and right child C (child F on right). What is its level-order (breadth-first) traversal?",
            correct="A B C D E F",
            distractors=["A B D E C F", "D B E A C F", "A C F B E D"],
            explanation="Breadth-first traversal visits level 0 (A), then level 1 (B, C), then level 2 (D, E, F).",
        ))
        medium.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", q_type="PARAGRAPH", marks=marks,
            question_text="Compare depth-first traversal and breadth-first traversal of a binary tree in terms of visiting strategy, auxiliary data structure used, and a practical use case for each.",
            expected_answer="Depth-first traversal explores down one path to a leaf before backtracking and uses a stack (or recursion); standard orders are preorder, inorder, and postorder, useful for expression tree evaluation and subtree processing. Breadth-first traversal visits nodes level by level using a queue, useful for finding the shortest path from the root or level-wise printing.",
            rubric="Award marks for visiting order contrast, stack vs queue distinction, standard DFS types, and valid practical application for each.",
            keywords="depth-first, breadth-first, stack, queue, level, preorder, inorder, postorder",
        ))

    if flags["expression"]:
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=11,
            question_text="An expression tree represents the arithmetic expression (A + B) * (C - D). What sequence is produced by a postorder traversal of this tree?",
            correct="A B + C D - *",
            distractors=["* + A B - C D", "A + B * C - D", "A B C D - + *"],
            explanation="Postorder (LRN) visits left subtree (A B +), right subtree (C D -), then root (*), giving A B + C D - *.",
        ))
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=12,
            question_text="Why must opening and closing parentheses be printed around each non-leaf subtree during an inorder traversal of an expression tree?",
            correct="To preserve operator precedence and subexpression grouping",
            distractors=[
                "To convert the output into postfix form",
                "To prevent visiting leaf nodes more than once",
                "Because binary operators require three operands",
            ],
            explanation="Without parentheses, an inorder traversal loses grouping (e.g., (A + B) * C could be misread as A + B * C).",
        ))

    if flags["complete"]:
        medium.append(_make_checkboxes(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=13,
            question_text="Which statements accurately compare complete and nearly complete binary trees? (Select all that apply.)",
            correct_items=[
                "Every complete binary tree is also nearly complete",
                "A nearly complete binary tree has the minimum possible height for its node count",
                "In a nearly complete binary tree, nodes on the last level are filled from the left",
            ],
            distractors=["A nearly complete binary tree must always contain exactly 2^H - 1 nodes"],
            explanation="A complete tree has all levels fully filled (2^H - 1 nodes). A nearly complete tree has minimum height with last-level nodes packed to the left, so every complete tree qualifies as nearly complete.",
        ))

    # ───────────────────────── HARD (Advanced) ─────────────────────────
    if flags["binary"] and flags["height_bounds"]:
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=1,
            question_text="A binary tree has 15 nodes spread across four levels, numbered 0 through 3 (root at level 0). Which conclusion MUST be true?",
            correct="The tree is necessarily a complete binary tree with 8 leaf nodes",
            distractors=[
                "The tree may be skewed with 1 leaf node",
                "The tree has at least one node with balance factor +2",
                "The tree has 7 leaf nodes and 8 internal nodes",
            ],
            explanation="Four levels (0 through 3) hold at most 2^4 - 1 = 15 nodes. Because all 15 positions are filled, every level (0 to 3) is completely full, making it a complete binary tree with 2^3 = 8 leaves.",
        ))
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=2,
            question_text="Determine whether a binary tree containing 17 nodes can fit within four levels, numbered 0 through 3 (root at level 0). Which justification is correct?",
            correct="No — four levels (0 through 3) hold at most 2^4 - 1 = 15 nodes, which is less than 17",
            distractors=[
                "Yes — the minimum nodes required for four levels is 4 <= 17",
                "Yes — a balanced tree of four levels can hold up to 31 nodes",
                "No — a binary tree cannot have an odd number of nodes",
            ],
            explanation="Four levels (0 through 3) hold at most 2^4 - 1 = 15 nodes. Storing 17 nodes requires at least 5 levels (0 through 4).",
        ))
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=3,
            question_text="For a binary tree storing N = 31 nodes (root at level 0), what is the difference between the maximum and minimum possible number of levels?",
            correct="26",
            distractors=["25", "27", "16"],
            explanation="Maximum levels = 31 (skewed chain of 31 nodes). Minimum levels = ceil(log2(31 + 1)) = 5 (complete tree, levels 0 through 4). Thus 31 - 5 = 26.",
        ))
        hard.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="HARD", q_type="SHORT_ANSWER", marks=marks,
            question_text="A binary tree has 15 nodes across four levels, numbered 0 through 3 (root at level 0). Determine whether it must be both balanced and complete, and justify your answer using level-capacity bounds.",
            expected_answer="Yes, it must be both complete and balanced. The maximum number of nodes in a binary tree of height 4 is 2^4 - 1 = 15. Because all 15 positions are occupied, every level (0..3) is completely full, so every node has identical left and right subtree heights (balance factor 0).",
            rubric="Award marks for computing max capacity 2^4 - 1 = 15, concluding every level is full (complete), and explaining why every node has balance factor 0 (balanced).",
            keywords="15, 2^4 - 1, complete, balanced, balance factor 0, justify",
        ))
        hard.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="HARD", q_type="PARAGRAPH", marks=marks,
            question_text="Analyze the relationship between node count N, minimum height H_min, maximum height H_max, and balance factor in a binary tree. Prove why maintaining balance keeps search paths logarithmic even as N grows large.",
            expected_answer="In a general binary tree of N nodes (height = number of levels), H_max = N (skewed chain, worst-case search path N) and H_min = ceil(log2(N + 1)) (levels packed tightly). A balanced binary tree enforces |HL - HR| <= 1 at every node, preventing degeneration into a single-branch chain and bounding height to O(log N) so root-to-leaf path lookups stay logarithmic.",
            rubric="Award marks for correct H_min/H_max expressions, explaining balance factor constraint |HL - HR| <= 1 at all nodes, comparing skewed vs balanced paths, and deriving logarithmic search depth.",
            keywords="H_min, H_max, balance factor, skewed, logarithmic, O(log N)",
        ))

    if flags["traversal"]:
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=4,
            question_text="Given a binary tree's inorder traversal D B E A F C and preorder traversal A B D E C F, determine its postorder traversal.",
            correct="D E B F C A",
            distractors=["D E B C F A", "B D E C F A", "E D B F C A"],
            explanation="From preorder, A is the root. Splitting inorder around A gives left subtree (D B E) and right subtree (F C). Preorder root B splits left into D (left) and E (right), postorder D E B. Preorder root C has F on its left in inorder, postorder F C. Combining gives D E B F C A.",
        ))
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=5,
            question_text="Given a binary tree's inorder traversal H D I B E A F C G and postorder traversal H I D E B F G C A, determine its preorder traversal.",
            correct="A B D H I E C F G",
            distractors=["A B D E H I C F G", "A C F G B D H I E", "A B H D I E C F G"],
            explanation="The last node in postorder (A) is the root. Left inorder (H D I B E) has root B (last among them in postorder), splitting into D (with H, I) and E. Right inorder (F C G) has root C with left F and right G. Preorder is A B D H I E C F G.",
        ))
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=6,
            question_text="Which pair of depth-first traversals is NOT sufficient to uniquely reconstruct an arbitrary binary tree with distinct node labels?",
            correct="Preorder and Postorder",
            distractors=[
                "Preorder and Inorder",
                "Inorder and Postorder",
                "Level-order and Inorder",
            ],
            explanation="Without inorder traversal to separate left and right subtrees, a single-child node cannot be distinguished as a left child versus a right child using only preorder and postorder.",
        ))
        hard.append(_make_tf(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks,
            statement="If a binary tree is strictly skewed to the left with N nodes, an iterative breadth-first traversal (queue) holds at most 1 node in the queue at any time, whereas a complete binary tree of N nodes holds approximately N/2 nodes on the bottom level.",
            answer=True,
            explanation="In a skewed tree each level has only 1 node so the queue size never exceeds 1; in a complete binary tree the last level holds about N/2 nodes simultaneously.",
        ))
        hard.append(_make_checkboxes(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=7,
            question_text="A binary tree has N distinct nodes (N >= 3). Which statements regarding traversal edge cases and complexity are ALWAYS true? (Select all that apply.)",
            correct_items=[
                "The first node of preorder equals the last node of postorder",
                "Every traversal visits each node exactly once",
                "For a skewed tree, both preorder and level-order visit nodes in the same order",
            ],
            distractors=["The first node of inorder is always the root of the tree"],
            explanation="The root is always first in preorder and last in postorder; every traversal visits each node once; on a single-branch skewed tree there is 1 node per level so preorder matches level-order. The first node of inorder is the leftmost node, not necessarily the root.",
        ))

    if flags["balance"]:
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=8,
            question_text="A binary tree's root has left subtree height 6 and right subtree height 3. Both subtrees are internally balanced. Determine the root's balance factor and the minimum change in subtree height required to restore balance.",
            correct="Balance factor = +3; reduce HL by 2 (or increase HR by 2)",
            distractors=[
                "Balance factor = +3; reduce HL by 3",
                "Balance factor = -3; increase HL by 2",
                "Balance factor = +3; reduce HL by 1",
            ],
            explanation="B = HL - HR = 6 - 3 = +3. Restoring balance requires |HL - HR| <= 1, so the gap of 3 must decrease by at least 2 (making |HL - HR| = 1).",
        ))

    if flags["expression"]:
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=9,
            question_text="An expression tree has root '-', left child '+' (with children '8' and '2'), and right child '*' (with children '3' and '4'). Evaluate the expression produced by its postorder traversal.",
            correct="-2",
            distractors=["28", "2", "18"],
            explanation="Postorder yields '8 2 + 3 4 * -'. Evaluating: (8 + 2) = 10, (3 * 4) = 12, then 10 - 12 = -2.",
        ))

    if flags["parenthetical"] and flags["degree"]:
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=10,
            question_text="Given the general tree A (B (C D) E F (G H I)), determine the total number of internal nodes and the maximum outdegree of any node.",
            correct="2 internal nodes (B and F); maximum outdegree 3 (at A and F)",
            distractors=[
                "3 internal nodes (A, B, F); maximum outdegree 3",
                "2 internal nodes (B and F); maximum outdegree 2",
                "6 internal nodes; maximum outdegree 3",
            ],
            explanation="Internal nodes exclude the root (A) and leaves (C, D, E, G, H, I), leaving only B and F (2 internal nodes). A has 3 children (B, E, F) and F has 3 children (G, H, I), so maximum outdegree is 3.",
        ))
        hard.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="HARD", q_type="PARAGRAPH", marks=marks,
            question_text="Evaluate the trade-offs between representing a general tree using an organization chart, an indented list, and a parenthetical listing. Determine which representation is most compact for machine serialization and justify how you would reconstruct node levels and parent-child relationships from it.",
            expected_answer="Organization charts visualize hierarchy clearly for humans but consume significant 2D space. Indented lists display parent-child nesting linearly but depend on consistent indentation. Parenthetical notation (e.g., A (B (C D) E)) is the most compact linear representation for storage/serialization: tracking parenthesis nesting depth with a stack assigns each node its level and attaches it to the parent at depth - 1.",
            rubric="Award marks for comparing all three formats, identifying parenthetical notation as compact for serialization, and explaining stack/depth-based reconstruction of levels and parents.",
            keywords="organization chart, indented list, parenthetical, stack, nesting depth, reconstruct",
        ))

    return {"EASY": easy, "MEDIUM": medium, "HARD": hard}


_SLIDE_COURSE_CODE_RE = re.compile(r"^[A-Z]{2,6}\s*\d{2,5}[A-Z0-9]*(?:[\.\-:\s]|$)")
_SLIDE_BOUNDARY_RE = re.compile(r"^-{2,}\s*SLIDE\s+\d+(?:\s+NOTES)?\s*-{2,}$", re.IGNORECASE)
_INLINE_COURSE_CODE_RE = re.compile(r"\b[A-Z]{2,6}\s*\d{3}[A-Z0-9]*[\.\-:]\s*[A-Z]")
_PROSE_VERB_RE = re.compile(
    r"\b(?:is|are|was|were|has|have|can|may|must|shall|will|equal|equals|states?|flows?|stores?|holds?|"
    r"points?|links?|connects?|assigns?|labels?|reduces?|finds?|computes?|calculates?|measures?|uses?|"
    r"contains?|consists?|defines?|represents?|operates?|changes?|produces?|requires?|eliminates?|"
    r"determines?|distinguishes?|refers?|means|denotes|serves?|allows?|prevents?|ensures?|sets?|resets?|"
    r"triggers?|latches?|switches?|depends?|follows?|returns?|checks?|traverses?|deletes?|allocates?)\b",
    re.IGNORECASE,
)
_FILLER_SLIDE_RE = re.compile(r"^(?:questions\??|thank\s+you\.{0,4}|thanks!?|any\s+questions\??|end\s+of\s+presentation\.?)$", re.IGNORECASE)
_SLIDE_AUTHOR_RE = re.compile(
    r"(?:\b(?:dr|prof|mr|mrs|ms)\.\s*|\b(?:department|university|institute|school|college|soc|sastra)\b|/[A-Za-z])",
    re.IGNORECASE,
)
_SLIDE_CITATION_RE = re.compile(
    r"(?:pseudocode\s+approach|edition\b|mcgraw|pearson|wiley|forouzan|gilberg|springer|copyright|all\s+rights\s+reserved)",
    re.IGNORECASE,
)
_SLIDE_META_RE = re.compile(r"^(?:\d{1,2}[/\-]\d{1,2}[/\-]\d{2,4}|\d+\s+of\s+\d+|page\s+\d+)$", re.IGNORECASE)
_ALGO_HEADER_RE = re.compile(r"^(?:algo|algorithm)\s+([A-Za-z][A-Za-z0-9_]*)\s*\(([^)]*)\)", re.IGNORECASE)
_EXAMPLE_CAPTION_RE = re.compile(r"(?:only\s+one\s+node\s*\(|in\s+which\s+search|data-\d+|consider\s+the\s+list\s+of)", re.IGNORECASE)
_FRAGMENT_BODY_START_RE = re.compile(r"^(?:perhaps|based\s+on|the\s+same\s+if|shown\s+in|see\s+table|see\s+fig|note\s*:)", re.IGNORECASE)


def _is_slide_noise_line(line: str) -> bool:
    s = (line or "").strip()
    if not s:
        return True
    if _SLIDE_BOUNDARY_RE.match(s) or _FILLER_SLIDE_RE.match(s):
        return True
    if _SLIDE_COURSE_CODE_RE.match(s) or _INLINE_COURSE_CODE_RE.search(s) or _SLIDE_AUTHOR_RE.search(s) or _SLIDE_CITATION_RE.search(s) or _SLIDE_META_RE.match(s):
        return True
    if _EXAMPLE_CAPTION_RE.search(s):
        return True
    if "&" in s and re.search(r"[A-Z][a-z]+\s+[A-Z]\.\s*[A-Z][a-z]+", s):
        return True
    alpha_words = [w for w in s.split() if re.search(r"[A-Za-z]", w)]
    if len(alpha_words) >= 2 and all(w.isupper() for w in alpha_words):
        return True
    return False


def _clean_human_phrase(text: str) -> str:
    s = re.sub(r"\s+", " ", (text or "").strip())
    s = s.strip(" .,:;")
    return s


def _camel_to_words(name: str) -> str:
    spaced = re.sub(r"([a-z0-9])([A-Z])", r"\1 \2", name or "")
    spaced = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1 \2", spaced)
    return re.sub(r"\s+", " ", spaced).strip()


def _is_heading_candidate(raw_line: str) -> Optional[str]:
    """Return clean heading title if raw_line looks like a standalone slide/section heading."""
    s = (raw_line or "").strip()
    if not s or _is_slide_noise_line(s):
        return None
    # Strip leading bullet or section number (e.g. "1. ", "• ")
    stripped = re.sub(r"^(?:[•✔\-*]+|\d+[\.\)])\s*", "", s).strip()
    if not stripped or _is_slide_noise_line(stripped):
        return None
    if _ALGO_HEADER_RE.match(stripped):
        return None
    words = stripped.split()
    if not (2 <= len(words) <= 6) or len(stripped) > 52:
        return None
    if stripped.endswith((".", ",", ";", "?", "!", ":")):
        return None
    if any(ch in stripped for ch in ("=", "(", ")", "->", "&&", "||")):
        return None
    if stripped.lower() in ("procedure", "algorithm", "algo", "example", "summary", "note", "notes", "introduction"):
        return None
    if stripped.lower().startswith(("in ", "the ", "a ", "an ", "if ", "else ", "for ", "while ", "set ", "find ", "return ", "delete ", "allocate ", "solve ", "eliminate ", "repeat ", "consider ", "from ", "like ")):
        return None
    if not re.match(r"^[A-Z]", stripped):
        return None
    return stripped


def _extract_prose_continuation(lines: List[str], start_idx: int) -> Optional[str]:
    """Join 1-2 clean prose sentence lines immediately after a heading — NEVER crossing a slide boundary or chaining slide titles."""
    buf: List[str] = []
    idx = start_idx
    while idx < len(lines) and len(buf) < 3:
        raw = lines[idx].strip()
        if not raw:
            idx += 1
            continue
        if _SLIDE_BOUNDARY_RE.match(raw) or _is_slide_noise_line(raw):
            break
        if _ALGO_HEADER_RE.match(raw):
            break
        # Stop at next heading line (short Title-Case/bulleted heading without sentence punctuation or verb)
        if buf and _is_heading_candidate(raw) and not raw.endswith(".") and not _PROSE_VERB_RE.search(raw):
            break
        if re.match(r"^(?:[•✔\-*]|\d+[\.\)])\s*[A-Z]", raw) and len(raw.split()) <= 6 and not raw.endswith("."):
            break
        clean = re.sub(r"^(?:[•✔\-*]|\d+[\.\)])\s*", "", raw).strip()
        # Reject lines that themselves are short dash-labeled titles (e.g. "Synchronous Sequential circuits - clocked")
        if not buf and " - " in clean and not clean.endswith(".") and not _PROSE_VERB_RE.search(clean):
            break
        # Reject equation-token lines (mostly symbols/variables)
        alpha_tokens = re.findall(r"[A-Za-z]{2,}", clean)
        if len(alpha_tokens) < 3:
            break
        if not buf and len(clean.split()) < 4:
            break
        if clean.endswith(":") and not buf:
            break
        if re.match(r"^(?:set|allocate|return|delete|loop|if|else|find|procedure)\b", clean, re.IGNORECASE) and not buf:
            break
        buf.append(clean)
        if clean.endswith("."):
            break
        idx += 1
    if not buf:
        return None
    joined = _clean_human_phrase(" ".join(buf))
    # Reject lines that look like concatenated slide titles with ZERO prose verb/predicate!
    if len(joined.split()) < 5 or len(joined) < 24:
        return None
    if not _PROSE_VERB_RE.search(joined):
        return None
    if _FRAGMENT_BODY_START_RE.match(joined):
        return None
    if _INLINE_COURSE_CODE_RE.search(joined):
        return None
    if re.search(r"(?:->|==|!=|<=|>=)", joined):
        return None
    return joined[:220]


def _extract_clean_definitions(text: str) -> List[Tuple[str, str]]:
    """Extract clean (term, definition) pairs from prose AND multi-line slide layouts."""
    raw_lines = [ln.strip() for ln in text.split("\n")]
    defs: List[Tuple[str, str]] = []
    seen_terms: set[str] = set()

    bad_term_words = JUNK_OPTION_WORDS | {
        "that", "which", "who", "this", "these", "those", "not", "only", "very",
        "most", "some", "theorem", "method", "list", "data", "structures", "rth",
        "procedure", "algorithm", "step", "value", "values", "case", "result",
        "table", "figure", "diagram", "chart", "graph", "section", "chapter", "slide",
    }

    def _term_stem_key(term: str) -> str:
        norm = re.sub(r"[^a-z0-9\s]", "", (term or "").lower()).strip()
        words = [w.rstrip("s") if len(w) > 3 else w for w in norm.split()]
        return " ".join(words)

    def _add(term: str, body: str) -> None:
        t_clean = _clean_human_phrase(term)
        b_clean = _clean_human_phrase(body)
        if not t_clean or not b_clean:
            return
        if _is_slide_noise_line(t_clean) or _is_slide_noise_line(b_clean):
            return
        if _FRAGMENT_BODY_START_RE.match(b_clean):
            return
        if re.search(r"(?:->|==|!=|\bdata-\d+\b|only\s+one\s+node\()", b_clean, re.IGNORECASE):
            return
        t_words = re.sub(r"[^a-z0-9\s]", "", t_clean.lower()).split()
        if not t_words or len(t_words) > 5:
            return
        # Reject terms referencing tables/figures/slides or pure generic words
        if any(w in {"table", "figure", "diagram", "slide", "page"} for w in t_words):
            return
        # Require at least one substantive word (allow multi-word headings like "Branch Method", "Series Resistors", "Thevenin's Theorem")
        if all(w in bad_term_words for w in t_words):
            return
        if len(t_words) == 1 and t_words[0] in bad_term_words:
            return
        stem_k = _term_stem_key(t_clean)
        if len(t_clean) < 4 or not stem_k or stem_k in seen_terms:
            return
        if len(b_clean.split()) < 4 or len(re.findall(r"[A-Za-z]{2,}", b_clean)) < 4:
            return
        seen_terms.add(stem_k)
        defs.append((t_clean, b_clean))

    # Pass 1: Multi-line heading + prose description (handles numbered laws, bulleted methods, section headings)
    i = 0
    while i < len(raw_lines):
        heading = _is_heading_candidate(raw_lines[i])
        if heading:
            # Skip single blank lines if any
            j = i + 1
            while j < len(raw_lines) and not raw_lines[j].strip():
                j += 1
            if j < len(raw_lines):
                body = _extract_prose_continuation(raw_lines, j)
                if body:
                    _add(heading, body)
        i += 1

    # Pass 2: Single-line explicit definition patterns ("X is ...", "X states that ...", "X: ...")
    clean_lines = [re.sub(r"^[•✔\-*\d\.\)\s]+", "", ln).strip() for ln in raw_lines]
    def_patterns = [
        re.compile(r"^(?:A|An|The)\s+([A-Za-z][A-Za-z0-9\s\-]{2,36}?)\s+(?:is|are|refers to|represents|denotes|defines|states that|means|consists of|contains|stores|connects|links|equals|gives)\s+(.{16,180})$"),
        re.compile(r"^([A-Za-z][A-Za-z0-9\s\-'()]{2,36}?)\s+(?:is|are|refers to|represents|denotes|defines|states that|means|consists of|contains|stores|connects|links|equals|gives)\s+(.{16,180})$"),
        re.compile(r"^([A-Za-z][A-Za-z0-9\s\-']{2,36}?)\s*[:—\-→=]\s+(.{16,180})$"),
    ]
    for ln in clean_lines:
        if _is_slide_noise_line(ln) or _ALGO_HEADER_RE.match(ln):
            continue
        if len(ln.split()) < 6 or len(ln.split()) > 35:
            continue
        for pat in def_patterns:
            m = pat.match(ln)
            if not m:
                continue
            term = m.group(1).strip(" .,:;")
            body = m.group(2).strip(" .,:;")
            # Reject single generic words like "Theorem", "Rth", or textbook titles
            if len(term.split()) == 1 and term.lower() in bad_term_words:
                continue
            if not re.search(r"\b(?:is|are|was|with|of|to|in|for|by|the|a|an|same|sum|equal|reduced|two|more)\b", body, re.IGNORECASE):
                continue
            _add(term, body)
            break

    return defs


def _extract_algorithms(text: str) -> List[Dict[str, Any]]:
    """Extract pseudocode algorithms (Algo/Algorithm Name(params)) and their conditions/steps."""
    lines = [ln.strip() for ln in text.split("\n") if ln.strip()]
    algos: List[Dict[str, Any]] = []
    seen_names: set[str] = set()
    i = 0
    while i < len(lines):
        m = _ALGO_HEADER_RE.match(lines[i])
        if not m:
            i += 1
            continue
        name = m.group(1).strip()
        params = re.sub(r"\s+", "", m.group(2).strip())
        if name.lower() in seen_names:
            i += 1
            continue
        block: List[str] = []
        j = i + 1
        while j < len(lines) and len(block) < 28:
            nxt = lines[j]
            if _ALGO_HEADER_RE.match(nxt):
                break
            if _is_slide_noise_line(nxt):
                break
            # Stop on any Title-Case section heading — INCLUDING operation headings like "Delete At Beginning" / "Insert At End"
            # IMPORTANT: case-sensitive so lowercase pseudocode statements like "delete sList" / "delete temp" stay INSIDE the block!
            is_op_heading = bool(
                re.match(r"^(?:Insert|Delete|Search|Remove|Update|Traverse)\s+[A-Z][A-Za-z\s]{2,36}$", nxt)
                and not any(ch in nxt for ch in ("(", ")", "=", "->", ";"))
                and len(nxt.split()) <= 5
            )
            if is_op_heading:
                break
            if _is_heading_candidate(nxt) and j > i + 3:
                break
            block.append(nxt)
            j += 1
        if len(block) >= 3:
            seen_names.add(name.lower())
            joined = " ".join(block)
            checks_empty = bool(re.search(r"==\s*NULL", joined, re.IGNORECASE))
            checks_non_empty = bool(re.search(r"!=\s*NULL", joined, re.IGNORECASE))
            checks_single = bool(
                re.search(r"slink\s*==\s*s?list|list\s+head\s*==\s*list\s+rear", joined, re.IGNORECASE)
            )
            has_loop = bool(re.search(r"\b(?:loop|while|for)\b", joined, re.IGNORECASE))
            # Match ONLY actual pseudocode statements (never slide heading prose!)
            allocates = any(
                bool(re.search(r"^(?:\d+[\.\)]\s*)*allocate\s+[A-Za-z_]", ln.strip(), re.IGNORECASE))
                for ln in block
            )
            deletes = any(
                bool(re.search(r"^(?:\d+[\.\)]\s*)*(?:delete\s+[A-Za-z_]|free\s*\()", ln.strip(), re.IGNORECASE))
                for ln in block
            )
            # Authoritative secondary guard: an Insert* algorithm that allocates a node never "deletes"
            if re.match(r"^insert", name, re.IGNORECASE) and allocates:
                deletes = False
            calls_search = bool(re.search(r"\bsearch[A-Za-z0-9_]*\s*\(", joined, re.IGNORECASE))
            returns_false = bool(re.search(r"\breturn\s+false\b", joined, re.IGNORECASE))
            updates_links = bool(re.search(r"(?:->|plink|slink|\bfore\b|\bback\b)", joined, re.IGNORECASE))
            algos.append({
                "name": name,
                "label": _camel_to_words(name),
                "params": params,
                "checks_empty": checks_empty,
                "checks_non_empty": checks_non_empty,
                "checks_single": checks_single,
                "has_loop": has_loop,
                "allocates": allocates,
                "deletes": deletes,
                "calls_search": calls_search,
                "returns_false": returns_false,
                "updates_links": updates_links,
                "step_count": len(block),
            })
        i = j
    return algos


def _extract_procedures(text: str) -> List[Dict[str, Any]]:
    """Extract named multi-step Procedure blocks from slide/notes text."""
    lines = [ln.strip() for ln in text.split("\n") if ln.strip()]
    procs: List[Dict[str, Any]] = []
    seen_titles: set[str] = set()
    last_heading: Optional[str] = None
    for i, ln in enumerate(lines):
        h = _is_heading_candidate(ln)
        if h:
            last_heading = h
            continue
        if re.match(r"^[•✔\-*\s]*procedure\b", ln, re.IGNORECASE) and last_heading:
            steps: List[str] = []
            j = i + 1
            while j < len(lines) and len(steps) < 6:
                sm = re.match(r"^(\d+)[\.\)]\s+(.{10,160})$", lines[j])
                if sm:
                    steps.append(_clean_human_phrase(sm.group(2)))
                    j += 1
                else:
                    break
            key = last_heading.lower()
            if len(steps) >= 2 and key not in seen_titles:
                seen_titles.add(key)
                procs.append({"title": last_heading, "steps": steps})
    return procs


def _ensure_four_unique_options(correct: str, candidates: List[str], fallbacks: List[str]) -> Optional[List[str]]:
    seen = {re.sub(r"[^a-z0-9+\-*/=<>]", "", (correct or "").lower())}
    picked: List[str] = []
    for pool in (candidates, fallbacks):
        for item in pool:
            clean = _clean_human_phrase(item)
            if not clean:
                continue
            k = re.sub(r"[^a-z0-9+\-*/=<>]", "", clean.lower())
            if not k or k in seen:
                continue
            seen.add(k)
            picked.append(clean)
            if len(picked) == 3:
                return picked
    return None


def _trim_words(text: str, max_len: int = 110) -> str:
    """Truncate strictly on a word boundary so options/stems never chop mid-word."""
    clean = _clean_human_phrase(text)
    if len(clean) <= max_len:
        return clean
    cut = clean[:max_len].rsplit(" ", 1)[0].rstrip(" ,;:-")
    return (cut if len(cut) >= 12 else clean[:max_len]).rstrip(".")


_MISCONCEPTION_SWAPS: List[Tuple[str, str]] = [
    ("entering", "leaving"),
    ("leaving", "entering"),
    ("increases", "drops"),
    ("drops", "increases"),
    ("same current", "same voltage"),
    ("same voltage", "same current"),
    ("in series", "in parallel"),
    ("in parallel", "in series"),
    ("two or more", "exactly one"),
    ("exactly one logical key sequences", "exactly one logical key sequence"),
    ("multiple", "only a single"),
    ("sum of", "product of"),
    ("inverse of", "direct value of"),
    ("not replicated", "replicated once per key sequence"),
    ("exist only once", "are duplicated for every ordering"),
    ("one battery and one resistor in series", "one battery and one resistor in parallel"),
    ("one current source and one resistor in parallel", "one current source and one resistor in series"),
    ("current source", "voltage source"),
    ("short circuit", "open circuit"),
    ("open circuit", "short circuit"),
    ("no external circuit", "an external short circuit"),
    ("predecessor", "successor"),
    ("successor", "predecessor"),
    ("empty", "full"),
    ("equal to", "strictly greater than"),
    ("closed loop", "open branch"),
    ("junction", "isolated terminal"),
]


def _is_tautology(text: str) -> bool:
    m = re.search(r"(.{10,}?)\s+(?:is\s+equal\s+to|equals|=)\s+(.{10,})", (text or "").lower().rstrip(" ."))
    if not m:
        return False
    lhs = re.sub(r"[^a-z0-9\s]", "", m.group(1)).strip()
    rhs = re.sub(r"[^a-z0-9\s]", "", m.group(2)).strip()
    return bool(lhs and rhs and (lhs == rhs or lhs.endswith(rhs) or rhs.endswith(lhs)))


def _generate_statement_misconceptions(body: str, limit: int = 3) -> List[str]:
    """Produce plausible, domain-relevant, non-tautological false variations of a real definition/law."""
    variants: List[str] = []
    seen = {body.lower().strip(" .")}
    low = body.lower()

    def _try_add(candidate: str) -> bool:
        c = candidate.strip()
        if not c:
            return False
        c = re.sub(r"\bexactly one ([A-Za-z]+(?: [A-Za-z]+){0,3}?) sequences\b", r"exactly one \1 sequence", c, flags=re.IGNORECASE)
        c = re.sub(r"\bonly a single ([A-Za-z]+(?: [A-Za-z]+){0,3}?) sequences\b", r"only a single \1 sequence", c, flags=re.IGNORECASE)
        if _is_tautology(c):
            return False
        key = c.lower().strip(" .")
        if key in seen:
            return False
        seen.add(key)
        variants.append(c[0].upper() + c[1:].rstrip(".") + ".")
        return len(variants) >= limit

    # High-quality semantic swaps first (never produce X == X tautologies!)
    if "sum of currents entering" in low and "sum of currents leaving" in low:
        _try_add("The product of currents entering a junction equals the product of currents leaving the junction.")
        _try_add("The sum of currents entering a junction is always strictly greater than the sum leaving it.")
        _try_add("The algebraic sum of currents around a closed loop is independent of the junctions.")
        if len(variants) >= limit:
            return variants
    if "sum of voltage increases" in low and "sum of voltage drops" in low:
        _try_add("The sum of voltage increases around a closed loop is always double the sum of voltage drops.")
        _try_add("The product of voltage increases around a closed loop equals the sum of voltage drops.")
        _try_add("The sum of voltage increases at a single junction equals the sum of voltage drops leaving it.")
        if len(variants) >= limit:
            return variants

    for src, dst in _MISCONCEPTION_SWAPS:
        if re.search(rf"\b{re.escape(src)}\b", low):
            mutated = re.sub(rf"\b{re.escape(src)}\b", dst, body, count=1, flags=re.IGNORECASE)
            if _try_add(mutated):
                return variants
    if len(variants) < limit and " is " in body:
        if _try_add(re.sub(r"\bis\b", "is not", body, count=1, flags=re.IGNORECASE)):
            return variants
    if len(variants) < limit and "same" in low:
        if _try_add(re.sub(r"\bsame\b", "different", body, count=1, flags=re.IGNORECASE)):
            return variants
    if len(variants) < limit and "equal" in low:
        if _try_add(re.sub(r"\bequal\b", "inversely proportional", body, count=1, flags=re.IGNORECASE)):
            return variants
    return variants


def _same_domain_term_distractors(term: str, all_terms: List[str]) -> List[str]:
    """Return plausible same-domain alternative terms (never random off-topic jargon)."""
    low = term.lower()
    candidates = [t for t in all_terms if t.lower() != low]
    if "list" in low:
        candidates.extend([
            "Single-key singly linked list",
            "Circular singly linked list",
            "Linear doubly linked list",
        ])
    elif "law" in low:
        candidates.extend([
            "Conservation of Momentum Principle",
            "Superposition Theorem",
            "Maximum Power Transfer Theorem",
        ])
    elif "method" in low:
        candidates.extend([
            "Source Transformation Method",
            "Superposition Analysis Method",
            "Two-Port Parameter Method",
        ])
    elif "resistor" in low:
        candidates.extend([
            "Voltage-controlled current source",
            "Open-circuit ideal branch",
            "Short-circuit ideal branch",
        ])
    elif "theorem" in low:
        candidates.extend([
            "Reciprocity Theorem",
            "Millman's Theorem",
            "Maximum Power Transfer Theorem",
        ])
    return candidates


def _build_flip_flop_table_bank(
    text: str,
    subject: str,
    marks: int,
) -> Dict[str, List[Dict[str, Any]]]:
    """Generate accurate, source-grounded sequential-circuit questions ONLY when explicit
    flip-flop characteristic table evidence is present in the extracted slide/image text."""
    low = (text or "").lower()
    has_table = bool(re.search(r"q\s*\(\s*t\s*\+\s*1\s*\)", low)) or (
        "no change" in low and "complement" in low and "reset" in low and "set" in low
    )
    has_jk = bool(re.search(r"jk\s*flip[\-\s]*flop", low))
    has_d = bool(re.search(r"\bd\s*flip[\-\s]*flop", low))
    has_t = bool(re.search(r"\bt\s*flip[\-\s]*flop", low))
    has_sync_async = bool(re.search(r"synchronous\s+sequential\s+circuits?\s*[-–]\s*clocked", low)) and bool(
        re.search(r"asynchronous\s+sequential\s+circuits?\s*[-–]\s*combinational\s+circuit\s+with\s+feedback", low)
    )
    if not (has_table and (has_jk or has_d or has_t)):
        return {"EASY": [], "MEDIUM": [], "HARD": []}

    easy: List[Dict[str, Any]] = []
    medium: List[Dict[str, Any]] = []
    hard: List[Dict[str, Any]] = []

    if has_jk:
        easy.append(_make_mcq(
            subject=subject, topic="JK Flip-Flop", difficulty="EASY", marks=marks, seed=1,
            question_text="According to the JK flip-flop characteristic table, what is the next state Q(t + 1) when J = 1 and K = 1?",
            correct="Q'(t) (Complement)",
            distractors=["Q(t) (No change)", "0 (Reset)", "1 (Set)"],
            explanation="From the JK flip-flop characteristic table: J=0, K=0 holds Q(t) (No change); J=0, K=1 resets to 0; J=1, K=0 sets to 1; J=1, K=1 complements to Q'(t).",
        ))
        easy.append(_make_tf(
            subject=subject, topic="JK Flip-Flop", difficulty="EASY", marks=marks,
            statement="In a JK flip-flop, setting J = 0 and K = 0 keeps the output unchanged at Q(t + 1) = Q(t).",
            answer=True,
            explanation="True. In the JK characteristic table, input (J=0, K=0) corresponds to No change: Q(t + 1) = Q(t).",
        ))
        medium.append(_make_mcq(
            subject=subject, topic="Flip-Flop Characteristic Tables", difficulty="MEDIUM", marks=marks, seed=2,
            question_text="In a JK flip-flop characteristic table, which input combination (J, K) produces a Reset state Q(t + 1) = 0, and which produces a Set state Q(t + 1) = 1?",
            correct="Reset: J = 0, K = 1; Set: J = 1, K = 0",
            distractors=[
                "Reset: J = 1, K = 0; Set: J = 0, K = 1",
                "Reset: J = 0, K = 0; Set: J = 1, K = 1",
                "Reset: J = 1, K = 1; Set: J = 0, K = 0",
            ],
            explanation="In the JK flip-flop characteristic table, J=0, K=1 gives Q(t + 1) = 0 (Reset), while J=1, K=0 gives Q(t + 1) = 1 (Set).",
        ))
        medium.append(_make_checkboxes(
            subject=subject, topic="JK Flip-Flop", difficulty="MEDIUM", marks=marks, seed=3,
            question_text="Which input-to-next-state mappings in the JK flip-flop characteristic table are TRUE? (Select all that apply.)",
            correct_items=[
                "J = 0, K = 0 gives Q(t + 1) = Q(t) (No change)",
                "J = 1, K = 1 gives Q(t + 1) = Q'(t) (Complement)",
                "J = 0, K = 1 gives Q(t + 1) = 0 (Reset)",
            ],
            distractors=[
                "J = 1, K = 0 gives Q(t + 1) = 0 (Reset)",
            ],
            explanation="J=0, K=0 holds Q(t); J=0, K=1 resets to 0; J=1, K=0 sets to 1; J=1, K=1 complements to Q'(t).",
        ))
        hard.append(_make_mcq(
            subject=subject, topic="JK Flip-Flop", difficulty="HARD", marks=marks, seed=4,
            question_text="A JK flip-flop currently stores Q(t) = 1. Determine the next state Q(t + 1) for the input sequences (J=1, K=1) followed by (J=0, K=1).",
            correct="0 after the first clock pulse, then 0 after the second clock pulse",
            distractors=[
                "0 after the first clock pulse, then 1 after the second clock pulse",
                "1 after the first clock pulse, then 0 after the second clock pulse",
                "1 after the first clock pulse, then 1 after the second clock pulse",
            ],
            explanation="Starting at Q = 1: (J=1, K=1) complements Q to Q' = 0. Next, (J=0, K=1) resets Q(t + 1) to 0.",
        ))

    if has_d and has_t:
        easy.append(_make_mcq(
            subject=subject, topic="T Flip-Flop", difficulty="EASY", marks=marks, seed=5,
            question_text="According to the T flip-flop characteristic table, what happens to the output Q(t + 1) when T = 1?",
            correct="Q'(t) (Complement)",
            distractors=["Q(t) (No change)", "Always 0 (Reset)", "Always 1 (Set)"],
            explanation="In a T flip-flop, T=0 produces No change (Q(t)), and T=1 complements the present state (Q'(t)).",
        ))
        medium.append(_make_mcq(
            subject=subject, topic="Flip-Flop Characteristic Tables", difficulty="MEDIUM", marks=marks, seed=6,
            question_text="How does a D flip-flop differ from a T flip-flop in its characteristic table?",
            correct="D sets Q(t + 1) directly to D (0 = Reset, 1 = Set), whereas T holds Q(t) for T = 0 and complements Q'(t) for T = 1",
            distractors=[
                "D complements Q'(t) for D = 1, whereas T always resets to 0 for T = 1",
                "D holds Q(t) for D = 0, whereas T directly copies T to Q(t + 1)",
                "Both D and T flip-flops output Q'(t) whenever their input is 0",
            ],
            explanation="From the characteristic tables: D=0 resets to 0 and D=1 sets to 1; T=0 holds Q(t) (No change) and T=1 complements to Q'(t).",
        ))
        hard.append(_make_mcq(
            subject=subject, topic="Flip-Flop Characteristic Tables", difficulty="HARD", marks=marks, seed=7,
            question_text="Evaluate which single input setting in a JK flip-flop produces the same next-state behavior as T = 1 in a T flip-flop, and which produces the same behavior as T = 0.",
            correct="T = 1 matches (J = 1, K = 1) (Complement); T = 0 matches (J = 0, K = 0) (No change)",
            distractors=[
                "T = 1 matches (J = 1, K = 0) (Set); T = 0 matches (J = 0, K = 1) (Reset)",
                "T = 1 matches (J = 0, K = 0) (No change); T = 0 matches (J = 1, K = 1) (Complement)",
                "T = 1 matches (J = 0, K = 1) (Reset); T = 0 matches (J = 1, K = 0) (Set)",
            ],
            explanation="T=1 toggles Q(t) to Q'(t), which equals (J=1, K=1). T=0 holds Q(t), which equals (J=0, K=0).",
        ))

    if has_sync_async:
        easy.append(_make_tf(
            subject=subject, topic="Sequential Circuits", difficulty="EASY", marks=marks,
            statement="Synchronous sequential circuits are clocked, whereas asynchronous sequential circuits operate as combinational circuits with feedback.",
            answer=True,
            explanation="True. Sequential circuits are classified into clocked synchronous sequential circuits and asynchronous sequential circuits formed by combinational circuits with feedback.",
        ))

    return {"EASY": easy, "MEDIUM": medium, "HARD": hard}


def _build_generic_candidate_bank(
    text: str,
    subject: str,
    topic: str,
    marks: int,
) -> Dict[str, List[Dict[str, Any]]]:
    """General-purpose, concept/algorithm/procedure-grounded bank with accurate per-question topics
    and technically plausible domain distractors across EASY, MEDIUM, HARD & all question types."""
    defs = _extract_clean_definitions(text)
    algos = _extract_algorithms(text)
    procs = _extract_procedures(text)
    if len(defs) < 2 and len(algos) < 2 and not procs:
        return {"EASY": [], "MEDIUM": [], "HARD": []}

    easy: List[Dict[str, Any]] = []
    medium: List[Dict[str, Any]] = []
    hard: List[Dict[str, Any]] = []

    def _cap_sentence(s: str) -> str:
        c = _clean_human_phrase(s)
        if not c:
            return c
        c = c[0].upper() + c[1:]
        return c if c.endswith(".") else c + "."

    # ---- A. Concept / Definition / Law Questions (each question carries its OWN accurate topic!) ----
    all_terms = [t for t, _ in defs]
    all_bodies = [b for _, b in defs]

    for i, (term, body) in enumerate(defs):
        q_topic = term  # Exact concept topic — never inherits an unrelated neighboring heading!
        other_bodies = [_cap_sentence(b) for b in all_bodies if b.lower() != body.lower()]
        body_clean = _cap_sentence(body)
        term_misconceptions = _generate_statement_misconceptions(body, limit=3)

        # EASY MCQ 1: Natural definition question (mix real sibling definitions + misconception mutations!)
        prioritized_dists: List[str] = []
        if other_bodies:
            prioritized_dists.extend(other_bodies[:2])
        prioritized_dists.extend(term_misconceptions[:2])
        prioritized_dists.extend(other_bodies[2:])
        if "list" in f"{term} {body}".lower():
            domain_body_fallbacks = [
                "A list where each node maintains only a single linear key ordering.",
                "A list in which every additional ordering requires storing a separate duplicated copy of the data.",
                "A contiguous array whose elements must be shifted whenever a key ordering changes.",
            ]
        else:
            domain_body_fallbacks = [
                "It requires duplicating all underlying entries for each independent constraint.",
                "It applies only to isolated single elements with no connecting relationships.",
                "It equates opposite quantities unconditionally regardless of boundary state.",
            ]
        body_dists = _ensure_four_unique_options(body_clean, prioritized_dists, domain_body_fallbacks)
        if body_dists:
            easy_def_stems = [
                f"What accurately defines {term}?",
                f"Which statement correctly describes {term}?",
                f"In technical terms, how is {term} characterized?",
            ]
            easy.append(_make_mcq(
                subject=subject, topic=q_topic, difficulty="EASY", marks=marks, seed=i + 1,
                question_text=easy_def_stems[i % len(easy_def_stems)],
                correct=body_clean,
                distractors=body_dists,
                explanation=f"{term}: {body_clean}",
            ))

        # EASY MCQ 2: Natural term-identification question (ONLY same-domain terms!)
        same_domain_terms = _same_domain_term_distractors(term, all_terms)
        term_dists = _ensure_four_unique_options(term, same_domain_terms, [])
        if term_dists:
            easy.append(_make_mcq(
                subject=subject, topic=q_topic, difficulty="EASY", marks=marks, seed=i,
                question_text=f"Which principle or structure is defined as: {body_clean}",
                correct=term,
                distractors=term_dists,
                explanation=f"This is the definition of {term}.",
            ))

        # EASY TRUE/FALSE (mix true and false using genuine misconception mutations!)
        if term_misconceptions and i % 2 == 1:
            easy.append(_make_tf(
                subject=subject, topic=q_topic, difficulty="EASY", marks=marks,
                statement=f"{term} states that {term_misconceptions[0][0].lower() + term_misconceptions[0][1:]}",
                answer=False,
                explanation=f"False. {term} actually states: {body_clean}",
            ))
        else:
            easy.append(_make_tf(
                subject=subject, topic=q_topic, difficulty="EASY", marks=marks,
                statement=f"{term} is accurately characterized as: {body_clean}",
                answer=True,
                explanation=f"True. {term}: {body_clean}",
            ))

        easy.append(_make_subjective(
            subject=subject, topic=q_topic, difficulty="EASY", q_type="SHORT_ANSWER", marks=marks,
            question_text=f"What is {term}, and what key property distinguishes it?",
            expected_answer=f"{term}: {body_clean}",
            rubric=f"Award full marks for accurately defining {term} and stating its core property.",
            keywords=", ".join(w for w in re.findall(r"[A-Za-z]{4,}", f"{term} {body}")[:5]),
        ))

        if i + 1 < len(defs):
            t2, b2 = defs[i + 1]
            # Avoid pairing duplicate-sounding concepts into comparison questions
            if t2.lower() == term.lower():
                continue
            pair_topic = f"{term} vs {t2}" if len(f"{term} vs {t2}") <= 55 else term
            b2_clean = _cap_sentence(b2)
            short_b1 = _trim_words(body, 260)
            short_b2 = _trim_words(b2, 260)
            m1_hint = term_misconceptions[0].rstrip(".") if term_misconceptions else f"{short_b2}"

            # EASY CHECKBOXES combining two real concepts with plausible swapped/misconception distractors
            easy.append(_make_checkboxes(
                subject=subject, topic=pair_topic, difficulty="EASY", marks=marks, seed=i + 2,
                question_text=f"Which statements accurately describe {term} and {t2}? (Select all that apply.)",
                correct_items=[
                    f"{term}: {body_clean}",
                    f"{t2}: {b2_clean}",
                ],
                distractors=[
                    f"{term}: {b2_clean}",
                    f"{t2}: {body_clean}",
                ],
                explanation=f"{term} is defined as '{body_clean}' while {t2} is defined as '{b2_clean}'.",
            ))

            # MEDIUM MCQ: Clean comparison with word-boundary trimming & swapped/conflated misconceptions
            med_def_stems = [
                f"How does {term} differ from {t2}?",
                f"Which option accurately contrasts {term} with {t2}?",
                f"When distinguishing {term} from {t2}, which description correctly matches each concept?",
            ]
            short_b1_mid = (short_b1[0].lower() + short_b1[1:]) if short_b1 else short_b1
            short_b2_mid = (short_b2[0].lower() + short_b2[1:]) if short_b2 else short_b2
            medium.append(_make_mcq(
                subject=subject, topic=pair_topic, difficulty="MEDIUM", marks=marks, seed=i + 3,
                question_text=med_def_stems[i % len(med_def_stems)],
                correct=f"{term}: {short_b1}; {t2}: {short_b2}",
                distractors=[
                    f"{term}: {short_b2}; {t2}: {short_b1}",
                    f"Both {term} and {t2} require that {short_b1_mid}",
                    f"Both {term} and {t2} require that {short_b2_mid}",
                ],
                explanation=f"{term} states: {body_clean} By contrast, {t2} states: {b2_clean}",
            ))
            medium.append(_make_tf(
                subject=subject, topic=pair_topic, difficulty="MEDIUM", marks=marks,
                statement=f"The defining rule '{short_b2}' describes {term} rather than {t2}.",
                answer=False,
                explanation=f"False. That rule describes {t2}, not {term}. {term}: {body_clean}",
            ))
            # Only add explicit misconception distractor if it is distinct from b2/short_b2 and non-empty
            chk_med_dists = [f"{term} is characterized by {short_b2_mid}."]
            if term_misconceptions:
                chk_med_dists.append(f"{term} states: {term_misconceptions[0].rstrip('.')}.")
            elif len(all_bodies) >= 3:
                extra_b = next((b for t, b in defs if t not in (term, t2)), None)
                if extra_b:
                    chk_med_dists.append(f"{term} is characterized by {_trim_words(extra_b, 220)}.")
            if len(chk_med_dists) == 2:
                medium.append(_make_checkboxes(
                    subject=subject, topic=pair_topic, difficulty="MEDIUM", marks=marks, seed=i + 4,
                    question_text=f"When distinguishing {term} and {t2}, which statements are technically accurate? (Select all that apply.)",
                    correct_items=[
                        f"{term} holds that {short_b1_mid}.",
                        f"{t2} holds that {short_b2_mid}.",
                    ],
                    distractors=chk_med_dists,
                    explanation=f"{term} and {t2} govern distinct properties: {term}: {body_clean} {t2}: {b2_clean}",
                ))
            medium.append(_make_subjective(
                subject=subject, topic=pair_topic, difficulty="MEDIUM", q_type="SHORT_ANSWER", marks=marks,
                question_text=f"Compare {term} and {t2}, highlighting the key distinction in their rules or behavior.",
                expected_answer=f"{term}: {body_clean} In contrast, {t2}: {b2_clean}",
                rubric=f"Award marks for accurately stating both {term} and {t2} and articulating their contrast.",
                keywords=f"{term}, {t2}, comparison, distinction",
            ))
            medium.append(_make_subjective(
                subject=subject, topic=pair_topic, difficulty="MEDIUM", q_type="PARAGRAPH", marks=marks,
                question_text=f"Explain how {term} and {t2} complement each other when solving practical problems.",
                expected_answer=f"{term} ({body.rstrip('.')}) and {t2} ({b2.rstrip('.')}) address complementary aspects of the analysis.",
                rubric=f"Evaluate clarity of explaining both {term} and {t2} and how they work together.",
                keywords=f"{term}, {t2}, application",
            ))

            # HARD: Genuine conceptual contradiction / misconception analysis with varied stems
            hard_mcq_templates = [
                (
                    f"Determine which conclusion MUST BE true if an analysis mistakenly substitutes the rule of {t2} in place of {term}.",
                    f"It violates {term}, which requires '{short_b1}', by imposing {t2}'s distinct rule ('{short_b2}')",
                    [
                        f"It remains valid because {term} and {t2} impose the same underlying condition",
                        f"It preserves {term} whenever the rule of {t2} is satisfied first",
                        f"It fails only when the quantities governed by {t2} are strictly positive",
                    ],
                ),
                (
                    f"Evaluate the boundary between {term} and {t2}. Under what reasoning error would someone falsely treat them as equivalent?",
                    f"Conflating '{short_b1}' ({term}) with '{short_b2}' ({t2}), ignoring that they constrain different aspects",
                    [
                        f"Assuming {term} applies only when {t2} cannot be evaluated",
                        f"Applying {term} and {t2} together in the same problem",
                        f"Treating {term} and {t2} as separate conditions that must both hold",
                    ],
                ),
                (
                    f"Suppose a proposed solution applies {t2} where {term} is strictly required. Justify the resulting error.",
                    f"The solution violates {term} ('{short_b1}') by enforcing {t2} ('{short_b2}') instead",
                    [
                        f"No error occurs because {term} and {t2} are mathematically interchangeable",
                        f"The solution becomes valid after swapping labels between {term} and {t2}",
                        f"Both {term} and {t2} are satisfied simultaneously by ignoring one condition",
                    ],
                ),
            ]
            h_stem, h_correct, h_dists = hard_mcq_templates[i % len(hard_mcq_templates)]
            hard.append(_make_mcq(
                subject=subject, topic=pair_topic, difficulty="HARD", marks=marks, seed=i + 5,
                question_text=h_stem,
                correct=h_correct,
                distractors=h_dists,
                explanation=f"{term} ({body_clean}) and {t2} ({b2_clean}) govern distinct rules and cannot be substituted for each other.",
            ))
            hard.append(_make_tf(
                subject=subject, topic=pair_topic, difficulty="HARD", marks=marks,
                statement=f"It is impossible to preserve technical correctness if {term} is treated as strictly equivalent to {t2}.",
                answer=True,
                explanation=f"True. {term} states '{body_clean}', whereas {t2} states '{b2_clean}'.",
            ))
            hard.append(_make_checkboxes(
                subject=subject, topic=pair_topic, difficulty="HARD", marks=marks, seed=i + 6,
                question_text=f"To justify correct application of {term} and {t2} under edge-case constraints, which statements are ALWAYS true? (Select all that apply.)",
                correct_items=[
                    f"{term} requires that {short_b1}.",
                    f"{t2} requires that {short_b2}.",
                ],
                distractors=[
                    f"{term} remains valid even if replaced directly by {t2}.",
                    f"{t2} actually defines: {short_b1}.",
                ],
                explanation=f"Correct analysis must satisfy both {term} and {t2} without conflating their definitions.",
            ))
            hard.append(_make_subjective(
                subject=subject, topic=pair_topic, difficulty="HARD", q_type="SHORT_ANSWER", marks=marks,
                question_text=f"Determine whether {term} and {t2} can be interchanged without altering analysis results, and justify your reasoning.",
                expected_answer=f"No. {term} states that {body.rstrip('.')}, whereas {t2} states that {b2.rstrip('.')}. Interchanging them violates their distinct conditions.",
                rubric="Award marks for stating No, citing both rules accurately, and explaining the resulting contradiction.",
                keywords=f"{term}, {t2}, justify, violate, interchangeable",
            ))
            hard.append(_make_subjective(
                subject=subject, topic=pair_topic, difficulty="HARD", q_type="PARAGRAPH", marks=marks,
                question_text=f"Analyze the trade-offs between {term} and {t2}. Determine scenarios where applying one fails or becomes inappropriate compared to the other, and justify your reasoning.",
                expected_answer=f"Since {term} involves {body.rstrip('.')} while {t2} involves {b2.rstrip('.')}, selecting the appropriate concept depends on system constraints.",
                rubric="Award marks for comparative analysis, concrete scenario, and clear justification.",
                keywords=f"{term}, {t2}, trade-offs, justify, scenario",
            ))

    # ---- B. Procedure / Multi-Step Method Questions (topic = procedure's own heading!) ----
    for idx, proc in enumerate(procs):
        title = proc["title"]
        steps = proc["steps"]
        first_step = _cap_sentence(steps[0])
        last_step = _cap_sentence(steps[-1])
        other_steps = [_cap_sentence(s) for s in steps[1:]]

        easy.append(_make_mcq(
            subject=subject, topic=title, difficulty="EASY", marks=marks, seed=20 + idx,
            question_text=f"In the procedure for {title}, what is the FIRST required step?",
            correct=first_step,
            distractors=_ensure_four_unique_options(first_step, other_steps, [
                "Compute the equivalent resistance directly before measuring voltage or current.",
                "Short-circuit all voltage sources before evaluating the open-circuit voltage.",
            ]) or other_steps[:3],
            explanation=f"The procedure for {title} begins by: {first_step}",
        ))
        if len(steps) >= 3:
            mid_step = _cap_sentence(steps[1])
            medium.append(_make_mcq(
                subject=subject, topic=title, difficulty="MEDIUM", marks=marks, seed=21 + idx,
                question_text=f"Which ordered sequence accurately represents the procedure for {title}?",
                correct=f"1) {_trim_words(steps[0], 60)} -> 2) {_trim_words(steps[1], 60)} -> 3) {_trim_words(steps[2], 60)}",
                distractors=[
                    f"1) {_trim_words(steps[2], 60)} -> 2) {_trim_words(steps[0], 60)} -> 3) {_trim_words(steps[1], 60)}",
                    f"1) {_trim_words(steps[1], 60)} -> 2) {_trim_words(steps[2], 60)} -> 3) {_trim_words(steps[0], 60)}",
                    f"1) {_trim_words(steps[0], 60)} -> 2) {_trim_words(steps[2], 60)} -> 3) {_trim_words(steps[1], 60)}",
                ],
                explanation=f"The exact sequence for {title} is step 1, then step 2, then step 3: {last_step}",
            ))
            hard.append(_make_mcq(
                subject=subject, topic=title, difficulty="HARD", marks=marks, seed=22 + idx,
                question_text=f"Evaluate why step 3 of the {title} procedure MUST BE performed after completing steps 1 and 2.",
                correct=f"Step 3 ({_trim_words(steps[2], 65)}) depends directly on the quantities found in steps 1 and 2",
                distractors=[
                    "Step ordering is arbitrary and produces the same value when earlier quantities are omitted",
                    "Step 3 eliminates the need to determine either of the first two quantities",
                    "Reversing steps 1 and 3 leaves the ratio unchanged",
                ],
                explanation=f"In {title}, '{mid_step}' and '{first_step}' are prerequisites for '{last_step}'.",
            ))
            hard.append(_make_checkboxes(
                subject=subject, topic=title, difficulty="HARD", marks=marks, seed=23 + idx,
                question_text=f"Which statements are ALWAYS true regarding the required steps for {title}? (Select all that apply.)",
                correct_items=[
                    f"Starts with: {first_step}",
                    f"Includes: {mid_step}",
                    f"Concludes with: {last_step}",
                ],
                distractors=[
                    "Omitting the first two steps still uniquely determines the equivalent resistance.",
                ],
                explanation=f"All three steps are required in sequence to evaluate {title}.",
            ))

    # ---- C. Algorithm / Pseudocode Questions (topic = algorithm's own name/label, grounded distractors!) ----
    if algos:
        def _algo_role(a: Dict[str, Any]) -> str:
            if a["deletes"]:
                return "deletes a node"
            if a["allocates"]:
                return "allocates and inserts a node"
            if a["calls_search"]:
                return "invokes search before updating"
            return "searches the structure"

        def _algo_guard(a: Dict[str, Any]) -> str:
            if a["checks_empty"] and a["checks_single"]:
                return "guards both empty (NULL) and single-node cases"
            if a["checks_empty"]:
                return "guards against an empty (NULL) list"
            if a["checks_non_empty"]:
                return "branches on whether the list is non-empty (sList != NULL)"
            return "relies on prior traversal"

        algo_names = [f"{a['label']} ({a['name']})" for a in algos]
        for idx, algo in enumerate(algos):
            name = algo["name"]
            label = algo["label"]
            params = algo["params"]
            a_topic = label  # Exact algorithm topic — never an unrelated section!

            if algo["deletes"]:
                purpose = f"removes an existing node while maintaining valid circular links"
            elif algo["allocates"]:
                purpose = f"allocates a new node and inserts it into the linked list"
            elif algo["calls_search"]:
                purpose = f"uses a search helper to locate position before updating links"
            else:
                purpose = f"traverses the circular doubly linked list to locate a target value"

            other_algos = [n for n in algo_names if name not in n]
            props: List[str] = []
            false_props: List[str] = []
            if algo["checks_empty"]:
                props.append("Checks whether the list is empty (NULL) before dereferencing pointers")
            else:
                false_props.append("Explicitly returns false immediately on sList == NULL before allocation")
            if algo["checks_non_empty"]:
                props.append("Branches on the non-empty structure case (sList != NULL)")
            if algo["checks_single"]:
                props.append("Handles the single-node boundary case separately")
            else:
                false_props.append("Contains a dedicated single-node deletion reset setting sList = NULL")
            if algo["allocates"]:
                props.append("Allocates a new node before updating link pointers")
                false_props.append("Deletes and frees an existing node instead of allocating a new one")
            elif algo["deletes"]:
                props.append("Frees/deletes the removed node after rewiring adjacent links")
                false_props.append("Allocates a new node to hold incoming data instead of freeing a node")
            else:
                false_props.append("Allocates a new node and inserts it at the head of the list")
            if algo["has_loop"]:
                props.append("Iterates with a loop while traversing the circular list")
            if algo["updates_links"]:
                props.append("Updates predecessor/successor link pointers")
            if algo["returns_false"]:
                props.append("Returns false when the operation cannot locate or process the target")

            # Guarantee 2 plausible algorithm-grounded false options for CHECKBOXES
            while len(false_props) < 2:
                extra = "Leaves both predecessor and successor pointers uninitialized after modifying links"
                if extra not in false_props:
                    false_props.append(extra)
                else:
                    false_props.append("Skips updating the adjacent node's backward link pointer during modification")

            if len(other_algos) >= 3:
                easy.append(_make_mcq(
                    subject=subject, topic=a_topic, difficulty="EASY", marks=marks, seed=40 + idx,
                    question_text=f"Which algorithm with parameter signature ({params}) {purpose}?",
                    correct=f"{label} ({name})",
                    distractors=other_algos[:3],
                    explanation=f"{name}({params}) {purpose}.",
                ))
            if props:
                easy.append(_make_tf(
                    subject=subject, topic=a_topic, difficulty="EASY", marks=marks,
                    statement=f"The algorithm {name}({params}) {props[0][0].lower() + props[0][1:]}.",
                    answer=True,
                    explanation=f"True. {name}({params}) includes: {'; '.join(props[:2])}.",
                ))
                easy.append(_make_subjective(
                    subject=subject, topic=a_topic, difficulty="EASY", q_type="SHORT_ANSWER", marks=marks,
                    question_text=f"State the purpose and key pointer/boundary checks performed by {name}({params}).",
                    expected_answer=f"{name}({params}) {purpose}. Key steps: {'; '.join(props)}.",
                    rubric=f"Award marks for identifying the operation performed by {name} and its key checks/updates.",
                    keywords=f"{name}, {label}, pointers, boundary",
                ))

            if len(props) >= 2:
                easy.append(_make_checkboxes(
                    subject=subject, topic=a_topic, difficulty="EASY", marks=marks, seed=41 + idx,
                    question_text=f"Which of the following actions are performed by {name}({params})? (Select all that apply.)",
                    correct_items=props[:2],
                    distractors=false_props[:2],
                    explanation=f"{name}({params}) performs: {'; '.join(props)}.",
                ))

            partner = next(
                (cand for cand in algos[idx + 1 :] if _algo_role(cand) != _algo_role(algo) or _algo_guard(cand) != _algo_guard(algo)),
                algos[idx + 1] if idx + 1 < len(algos) else None,
            )
            if partner is not None:
                a2 = partner
                both_insert = algo["allocates"] and not algo["deletes"] and a2["allocates"] and not a2["deletes"]
                both_delete = algo["deletes"] and a2["deletes"]
                if both_insert:
                    pair_topic = "Linked List Insertion Operations"
                elif both_delete:
                    pair_topic = "Linked List Deletion Operations"
                else:
                    pair_topic = f"{label} vs {a2['label']}" if len(f"{label} vs {a2['label']}") <= 55 else label
                med_algo_stems = [
                    f"Compare {name}({params}) and {a2['name']}({a2['params']}). Which statement accurately distinguishes their behavior?",
                    f"How do {name}({params}) and {a2['name']}({a2['params']}) differ in operation and boundary handling?",
                    f"When choosing between {name}({params}) and {a2['name']}({a2['params']}), which contrast is technically accurate?",
                ]
                # Operation-specific, non-recycled distractors grounded in exact algorithm traits!
                if both_insert:
                    comp_dists = [
                        f"{name} returns false when the list is empty, whereas {a2['name']} ignores the target key when inserting",
                        f"{name} modifies only predecessor links (plink), whereas {a2['name']} modifies only successor links (slink)",
                        f"{name} deletes an existing node before allocating, whereas {a2['name']} inserts directly into an array",
                    ]
                    if idx % 2 == 1:
                        comp_dists = [
                            f"{name} requires matching an existing node's key before linking, whereas {a2['name']} deletes the tail node",
                            f"{name} skips checking sList != NULL, whereas {a2['name']} leaves both plink and slink unassigned",
                            f"{name} traverses backward via plink to locate a key, whereas {a2['name']} reverses existing list pointers",
                        ]
                elif both_delete:
                    comp_dists = [
                        f"{name} allocates a replacement node before freeing, whereas {a2['name']} skips resetting sList on a single-node list",
                        f"{name} leaves the removed node linked via slink, whereas {a2['name']} never updates plink",
                        f"{name} ignores the empty-list (NULL) check, whereas {a2['name']} returns true when empty",
                    ]
                else:
                    comp_dists = [
                        f"{name} {_algo_role(a2)} ({_algo_guard(a2)}), whereas {a2['name']} {_algo_role(algo)} ({_algo_guard(algo)})",
                        f"{name} omits updating sList->plink on link changes, whereas {a2['name']} omits updating slink",
                        f"{name} terminates without checking boundary conditions, whereas {a2['name']} allocates duplicate nodes",
                    ]
                medium.append(_make_mcq(
                    subject=subject, topic=pair_topic, difficulty="MEDIUM", marks=marks, seed=42 + idx,
                    question_text=med_algo_stems[idx % len(med_algo_stems)],
                    correct=f"{name} {_algo_role(algo)} ({_algo_guard(algo)}), whereas {a2['name']} {_algo_role(a2)} ({_algo_guard(a2)})",
                    distractors=comp_dists,
                    explanation=f"{name} {_algo_role(algo)} ({_algo_guard(algo)}), while {a2['name']} {_algo_role(a2)} ({_algo_guard(a2)}).",
                ))
                medium.append(_make_tf(
                    subject=subject, topic=pair_topic, difficulty="MEDIUM", marks=marks,
                    statement=f"Both {name}({params}) and {a2['name']}({a2['params']}) leave all predecessor and successor links unchanged.",
                    answer=False,
                    explanation=f"False. These operations inspect and/or rewire predecessor and successor links to preserve circular list integrity.",
                ))

            if algo["checks_empty"] or algo["checks_single"]:
                edge_desc = (
                    "the structure is empty (NULL) or contains only a single node"
                    if (algo["checks_empty"] and algo["checks_single"])
                    else "the structure is empty (NULL)"
                )
                correct_edge = (
                    "Return false when empty; if deleting the sole remaining node, free it and reset the list pointer(s) to NULL"
                    if (algo["deletes"] and algo["checks_single"])
                    else "Return false without dereferencing a NULL pointer, avoiding invalid memory access"
                    if algo["returns_false"]
                    else "Initialize or reset head/list pointers safely before updating adjacent links"
                )
                algo_hard_stems = [
                    f"Analyze the edge case in {name}({params}) when {edge_desc}. Which outcome MUST BE enforced to keep the structure valid?",
                    f"Determine whether omitting the guard for '{edge_desc}' causes {name}({params}) to violate pointer safety. Which statement is right?",
                    f"In a worst-case boundary trace of {name}({params}) on '{edge_desc}', how must the algorithm preserve structural integrity?",
                ]
                hard.append(_make_mcq(
                    subject=subject, topic=a_topic, difficulty="HARD", marks=marks, seed=44 + idx,
                    question_text=algo_hard_stems[idx % len(algo_hard_stems)],
                    correct=correct_edge,
                    distractors=[
                        "Dereference the NULL pointer directly so the traversal loop exits immediately",
                        "Leave the dangling link pointing to the freed node so subsequent searches terminate",
                        "Omit the boundary guard because a circular doubly linked list always has at least two nodes",
                    ],
                    explanation=f"{name}({params}) explicitly guards boundary cases ({edge_desc}) to prevent dangling or NULL dereferences.",
                ))
                hard.append(_make_checkboxes(
                    subject=subject, topic=a_topic, difficulty="HARD", marks=marks, seed=45 + idx,
                    question_text=f"When evaluating boundary conditions for {name}({params}), which statements are ALWAYS true? (Select all that apply.)",
                    correct_items=[
                        f"{name} guards against empty-list/NULL access" if algo["checks_empty"] else f"{name} maintains valid link consistency across updates",
                        "Single-node updates require resetting links safely to avoid dangling pointers" if algo["checks_single"] else f"{name} updates predecessor/successor links carefully to preserve circularity",
                    ],
                    distractors=[
                        "Skipping NULL checks preserves safety whenever the list is initially empty.",
                        "Leaving a freed node referenced by an adjacent link preserves circular traversal.",
                    ],
                    explanation=f"Preserving circular link invariants in {name}({params}) requires strict edge-case handling.",
                ))
                hard.append(_make_tf(
                    subject=subject, topic=a_topic, difficulty="HARD", marks=marks,
                    statement=f"In {name}({params}), it is impossible to preserve safe execution if the empty-list (NULL) guard is removed before dereferencing node pointers.",
                    answer=True,
                    explanation=f"True. Without the NULL guard, dereferencing pointers on an empty structure triggers invalid memory access.",
                ))
            elif algo["checks_non_empty"] and algo["allocates"]:
                if idx % 2 == 0:
                    hard.append(_make_mcq(
                        subject=subject, topic=a_topic, difficulty="HARD", marks=marks, seed=46 + idx,
                        question_text=f"Determine whether {name}({params}) can correctly insert into an initially empty structure (sList == NULL). Which justification is right?",
                        correct="Yes — the new node first points to itself via both links, forming a valid single-node circular list",
                        distractors=[
                            "No — inserting into an empty list always dereferences NULL before allocation",
                            "No — the algorithm requires at least two existing nodes before rewiring links",
                            "Yes — it leaves both links as NULL until a second node is inserted",
                        ],
                        explanation=f"{name}({params}) initializes newnode's predecessor and successor links to newnode itself before checking non-emptiness.",
                    ))
                else:
                    hard.append(_make_mcq(
                        subject=subject, topic=a_topic, difficulty="HARD", marks=marks, seed=46 + idx,
                        question_text=f"Suppose {name}({params}) receives an empty list pointer. Evaluate which pointer initialization makes the single-node edge case feasible.",
                        correct="Setting both predecessor and successor links of newnode to point to newnode itself before checking non-emptiness",
                        distractors=[
                            "Setting both links of newnode to NULL and skipping list pointer assignment",
                            "Dereferencing sList->plink before checking whether sList is non-empty",
                            "Pointing only the successor link to newnode while leaving the predecessor link as NULL",
                        ],
                        explanation=f"{name}({params}) initializes newnode's predecessor and successor links to newnode itself before checking non-emptiness.",
                    ))
                hard.append(_make_checkboxes(
                    subject=subject, topic=a_topic, difficulty="HARD", marks=marks, seed=47 + idx,
                    question_text=f"To evaluate pointer safety and edge cases in {name}({params}), which statements are ALWAYS true? (Select all that apply.)",
                    correct_items=[
                        "Initializing newnode's own links to itself handles the single-node circular edge case.",
                        "When the structure is non-empty, both adjacent links must be rewired to keep the circle intact.",
                    ],
                    distractors=[
                        "Rewiring only the successor link preserves doubly-linked backward traversal.",
                        "Checking non-emptiness after dereferencing sList->plink avoids NULL access.",
                    ],
                    explanation=f"{name}({params}) preserves circular invariants across both empty and non-empty cases.",
                ))

            if len(props) >= 2:
                hard.append(_make_subjective(
                    subject=subject, topic=a_topic, difficulty="HARD", q_type="PARAGRAPH", marks=marks,
                    question_text=f"Analyze the edge cases, pointer invariants, and failure conditions of {name}({params}). Justify why each link update and boundary check must be executed in order.",
                    expected_answer=f"{name}({params}) ensures valid circular structure invariants by handling: {'; '.join(props)}. Reordering pointer updates before saving adjacent references would sever the list or cause dangling/NULL dereferences.",
                    rubric="Award marks for identifying boundary cases, justifying pointer update order, and explaining failure modes if checks are omitted.",
                    keywords=f"{name}, edge case, pointer, invariant, justify",
                ))

    return {"EASY": easy, "MEDIUM": medium, "HARD": hard}


def _target_difficulty_slots(requested: str, quantity: int) -> List[str]:
    req = (requested or "MIXED").upper()
    if req in ("EASY", "MEDIUM", "HARD"):
        return [req] * quantity
    # Balanced MIXED distribution (e.g., 10 -> 4 EASY, 3 MEDIUM, 3 HARD)
    slots: List[str] = []
    cycle = ("EASY", "MEDIUM", "HARD")
    for i in range(quantity):
        slots.append(cycle[i % 3])
    return slots


def synthesize_placement_questions(
    cleaned_text: str,
    *,
    subject: str,
    quantity: int,
    difficulty: str,
    question_types: Sequence[str],
    marks_per_question: int,
    active_topics: Sequence[str],
    source_lines: Sequence[str],
    exclude_questions: Optional[Sequence[str]] = None,
) -> Dict[str, Any]:
    """Build validated, non-duplicate placement questions matching exact difficulty & types."""
    # Prefer a noun-phrase topic label over action/step headings like "Insert at Beginning"
    def _is_action_heading(t: str) -> bool:
        return bool(re.match(r"^(?:insert|delete|remove|add|update|search|find|compute|calculate)\b", (t or "").strip(), re.IGNORECASE))

    clean_topics = [t for t in (active_topics or []) if t and not _is_slide_noise_line(t)]
    noun_topics = [t for t in clean_topics if not _is_action_heading(t)]
    primary_topic = noun_topics[0] if noun_topics else (clean_topics[0] if clean_topics else subject)
    # Normalize topic label cleanly so awkward PDF headings don't leak into questions
    if len(primary_topic.split()) > 5 or primary_topic.lower().startswith(("a tree ", "in other ")):
        if "tree" in cleaned_text.lower():
            primary_topic = "Trees"
        else:
            primary_topic = subject

    tree_bank = _build_tree_candidate_bank(cleaned_text, subject, primary_topic, marks_per_question)
    ff_bank = _build_flip_flop_table_bank(cleaned_text, subject, marks_per_question)
    has_rich_domain_bank = (sum(len(v) for v in tree_bank.values()) + sum(len(v) for v in ff_bank.values())) >= 6
    generic_bank = {"EASY": [], "MEDIUM": [], "HARD": []} if has_rich_domain_bank else _build_generic_candidate_bank(
        cleaned_text, subject, primary_topic, marks_per_question
    )

    bank: Dict[str, List[Dict[str, Any]]] = {}
    for diff_key in ("EASY", "MEDIUM", "HARD"):
        bank[diff_key] = tree_bank[diff_key] + ff_bank[diff_key] + generic_bank[diff_key]

    excluded = {re.sub(r"[^a-z0-9]", "", q.lower()) for q in (exclude_questions or [])}
    allowed_types = list(dict.fromkeys(question_types)) or ["MCQ"]
    slots = _target_difficulty_slots(difficulty, quantity)

    selected: List[Dict[str, Any]] = []
    rejected_count = 0
    warnings: List[str] = []

    def _try_pick(
        diff_key: str,
        desired_type: Optional[str],
        *,
        allow_same_concept: bool = False,
        allow_same_topic: bool = False,
    ) -> Optional[Dict[str, Any]]:
        nonlocal rejected_count
        pool = bank.get(diff_key, [])
        used_topics = {
            re.sub(r"[^a-z0-9]+", " ", str(s.get("topic") or "").lower()).strip()
            for s in selected
            if s.get("topic")
        }
        for cand in pool:
            if desired_type and cand["questionType"] != desired_type:
                continue
            key = re.sub(r"[^a-z0-9]", "", cand["questionText"].lower())
            if key in excluded:
                continue
            if not allow_same_concept and any(
                are_questions_concept_duplicates(cand, prev) for prev in selected
            ):
                continue
            cand_topic = re.sub(r"[^a-z0-9]+", " ", str(cand.get("topic") or "").lower()).strip()
            if not allow_same_topic and cand_topic and cand_topic in used_topics:
                continue
            ok, reasons = validate_generated_question(
                cand,
                source_lines=source_lines,
                requested_difficulty=diff_key,
                allowed_topics=(),
            )
            if not ok:
                rejected_count += 1
                logger.info(
                    "question_quality REJECT: topic=%r type=%s diff=%s stem=%r reasons=%s",
                    cand.get("topic"),
                    cand.get("questionType"),
                    diff_key,
                    (cand.get("questionText") or "")[:120],
                    reasons,
                )
                continue
            return cand
        return None

    for i, slot_diff in enumerate(slots):
        desired_type = allowed_types[i % len(allowed_types)]
        # Pass 1: desired type, distinct concept AND distinct topic
        picked = _try_pick(slot_diff, desired_type, allow_same_concept=False, allow_same_topic=False)
        # Pass 2: desired type, distinct concept (allow same topic only if needed)
        if picked is None:
            picked = _try_pick(slot_diff, desired_type, allow_same_concept=False, allow_same_topic=True)
        if picked is None:
            # Pass 3: any allowed requested type at the EXACT same difficulty, distinct concept first
            for allow_topic in (False, True):
                for alt_type in allowed_types:
                    if alt_type == desired_type:
                        continue
                    picked = _try_pick(slot_diff, alt_type, allow_same_concept=False, allow_same_topic=allow_topic)
                    if picked is not None:
                        break
                if picked is not None:
                    break
        if picked is None:
            # Pass 4: quota fallback only when no distinct-concept candidate exists
            for alt_type in [desired_type] + [t for t in allowed_types if t != desired_type]:
                picked = _try_pick(slot_diff, alt_type, allow_same_concept=True, allow_same_topic=True)
                if picked is not None:
                    break
        if picked is None:
            continue
        key = re.sub(r"[^a-z0-9]", "", picked["questionText"].lower())
        excluded.add(key)
        # Ensure marks respect officer setting (minimum 4 for PARAGRAPH if officer picked < 4)
        picked_copy = dict(picked)
        picked_copy["marks"] = max(marks_per_question, 4) if picked_copy["questionType"] == "PARAGRAPH" else marks_per_question
        selected.append(picked_copy)

    if len(selected) < quantity:
        warnings.append(
            f"Generated {len(selected)} of {quantity} requested {(difficulty or 'MIXED').upper()} question(s) "
            "grounded strictly in the uploaded document's concepts. No low-quality slide copies or filler "
            "questions were added. Upload additional material or select MIXED difficulty for more questions."
        )

    dist = dict(Counter(q["difficulty"] for q in selected))
    return {
        "questions": selected,
        "warnings": warnings,
        "difficultyDistribution": dist,
        "rejectedByQualityGate": rejected_count,
    }

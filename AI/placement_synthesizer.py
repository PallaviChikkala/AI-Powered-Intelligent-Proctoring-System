"""Concept-grounded placement examination question synthesizer for Mode B.

Treats the uploaded study material strictly as an internal knowledge source.
Never quotes, names, or asks students to consult the uploaded document, and
scales actual cognitive complexity across EASY, MEDIUM, HARD, and MIXED.
"""

from __future__ import annotations

import math
import re
from collections import Counter
from typing import Any, Dict, List, Optional, Sequence, Tuple

from AI.question_quality import JUNK_OPTION_WORDS, validate_generated_question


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
            question_text="A binary tree has 4 levels (root at level 0, so the longest root-to-leaf path contains 4 nodes, i.e., height H = 4). What is the maximum number of nodes it can contain?",
            correct="15",
            distractors=["7", "16", "31"],
            explanation="Using height H = number of levels (root at level 0 -> max leaf level H - 1), the maximum number of nodes is 2^H - 1 = 2^4 - 1 = 15.",
        ))
        medium.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=2,
            question_text="Using height H as the maximum number of nodes on any root-to-leaf path, what is the minimum possible height of a binary tree containing 12 nodes?",
            correct="4",
            distractors=["3", "5", "12"],
            explanation="With H = 3 levels the maximum capacity is 2^3 - 1 = 7 nodes, which is insufficient. With H = 4 levels the capacity is 2^4 - 1 = 15 >= 12, so minimum height is ceil(log2(12 + 1)) = 4.",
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
            statement="For a binary tree with height H = 5 (counting levels from root at level 0 through level 4), the minimum number of nodes it must contain is 5.",
            answer=True,
            explanation="To reach 5 distinct levels, there must be at least one node at each level (levels 0, 1, 2, 3, and 4), giving N_min = H = 5.",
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
            question_text="A binary tree has 15 nodes and height H = 4 (counting height as the number of levels, with the root at level 0 and deepest leaf at level 3). Which conclusion MUST be true?",
            correct="The tree is necessarily a complete binary tree with 8 leaf nodes",
            distractors=[
                "The tree may be skewed with 1 leaf node",
                "The tree has at least one node with balance factor +2",
                "The tree has 7 leaf nodes and 8 internal nodes",
            ],
            explanation="For H = 4 levels, maximum capacity is 2^4 - 1 = 15. Because all 15 slots are filled, every level (0 to 3) is completely full, making it a complete binary tree with 2^3 = 8 leaves.",
        ))
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=2,
            question_text="Determine whether a binary tree containing 17 nodes can have a height of 4 (counting levels, root at level 0 through level 3). Which justification is correct?",
            correct="No — a height-4 binary tree holds at most 2^4 - 1 = 15 nodes, which is less than 17",
            distractors=[
                "Yes — the minimum nodes required for height 4 is 4 <= 17",
                "Yes — a balanced tree of height 4 can hold up to 31 nodes",
                "No — a binary tree cannot have an odd number of nodes",
            ],
            explanation="Height H = 4 levels can hold at most 2^4 - 1 = 15 nodes. Storing 17 nodes requires at least ceil(log2(18)) = 5 levels.",
        ))
        hard.append(_make_mcq(
            subject=subject, topic=eff_topic, difficulty="HARD", marks=marks, seed=3,
            question_text="For a binary tree storing N = 31 nodes (height H = number of levels on the longest root-to-leaf path), what is the difference H_max - H_min between its maximum and minimum possible heights?",
            correct="26",
            distractors=["25", "27", "16"],
            explanation="H_max = N = 31 (skewed tree). H_min = ceil(log2(31 + 1)) = ceil(log2(32)) = 5 (complete tree). Thus H_max - H_min = 31 - 5 = 26.",
        ))
        hard.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="HARD", q_type="SHORT_ANSWER", marks=marks,
            question_text="A binary tree has 15 nodes and height 4 (root at level 0, height = number of levels). Determine whether it must be a balanced and complete binary tree, and justify your answer using height-node bounds.",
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


def _extract_clean_definitions(text: str) -> List[Tuple[str, str]]:
    """Extract clean (term, definition) pairs from arbitrary technical study material."""
    lines = [re.sub(r"^[•✔\-*\d\.\)\s]+", "", ln).strip() for ln in text.split("\n")]
    defs: List[Tuple[str, str]] = []
    seen_terms = set()

    def_patterns = [
        re.compile(r"^(?:A|An|The)\s+([A-Za-z][A-Za-z0-9\s\-]{2,32}?)\s+(?:is|are|refers to|represents|denotes|defines)\s+(.{18,180})$"),
        re.compile(r"^([A-Za-z][A-Za-z0-9\s\-]{2,32}?)\s*[:—\-]\s+(.{18,180})$"),
    ]
    for ln in lines:
        if len(ln.split()) < 6 or len(ln.split()) > 35:
            continue
        for pat in def_patterns:
            m = pat.match(ln)
            if not m:
                continue
            term = m.group(1).strip(" .,:;")
            body = m.group(2).strip(" .,:;")
            t_words = term.lower().split()
            bad_term_words = JUNK_OPTION_WORDS | {"that", "which", "who", "this", "these", "those", "not", "only", "very", "most", "some"}
            if not t_words or any(w in bad_term_words for w in t_words):
                continue
            if len(term) < 3 or term.lower() in seen_terms:
                continue
            if len(body.split()) < 4:
                continue
            seen_terms.add(term.lower())
            defs.append((term, body))
            break
    return defs


def _build_generic_candidate_bank(
    text: str,
    subject: str,
    topic: str,
    marks: int,
) -> Dict[str, List[Dict[str, Any]]]:
    """Concept-grounded fallback for non-Tree study materials (zero slide-excerpt wording)."""
    defs = _extract_clean_definitions(text)
    if len(defs) < 2:
        return {"EASY": [], "MEDIUM": [], "HARD": []}

    eff_topic = topic or subject
    easy: List[Dict[str, Any]] = []
    medium: List[Dict[str, Any]] = []
    hard: List[Dict[str, Any]] = []

    all_terms = [t for t, _ in defs]
    all_bodies = [b for _, b in defs]

    for i, (term, body) in enumerate(defs):
        other_terms = [t for t in all_terms if t.lower() != term.lower()]
        other_bodies = [b for b in all_bodies if b.lower() != body.lower()]
        body_clean = body[0].upper() + body[1:]
        if not body_clean.endswith("."):
            body_clean += "."

        # EASY: Definition recognition (clean, standalone)
        if len(other_terms) >= 3:
            easy.append(_make_mcq(
                subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=i,
                question_text=f"Which concept in {eff_topic} is best described as: {body_clean}",
                correct=term,
                distractors=other_terms[:3],
                explanation=f"{term} is characterized as: {body_clean}",
            ))
        if len(other_bodies) >= 3:
            easy.append(_make_mcq(
                subject=subject, topic=eff_topic, difficulty="EASY", marks=marks, seed=i + 1,
                question_text=f"In {eff_topic}, which statement accurately describes {term}?",
                correct=body_clean,
                distractors=[(b[0].upper() + b[1:].rstrip(".") + ".") for b in other_bodies[:3]],
                explanation=f"{term} refers to: {body_clean}",
            ))
        easy.append(_make_tf(
            subject=subject, topic=eff_topic, difficulty="EASY", marks=marks,
            statement=f"In {eff_topic}, {term.lower()} is accurately characterized as {body.rstrip('.')}.",
            answer=True,
            explanation=f"This accurately reflects the definition of {term}.",
        ))
        easy.append(_make_subjective(
            subject=subject, topic=eff_topic, difficulty="EASY", q_type="SHORT_ANSWER", marks=marks,
            question_text=f"Define {term} and state its fundamental role in {eff_topic}.",
            expected_answer=f"{term}: {body_clean}",
            rubric=f"Award full marks for clearly explaining {term} and its core property.",
            keywords=", ".join(w for w in re.findall(r"[A-Za-z]{4,}", f"{term} {body}")[:5]),
        ))

        # MEDIUM: Comparisons & applications between pairs of concepts
        if i + 1 < len(defs):
            t2, b2 = defs[i + 1]
            b2_clean = b2[0].upper() + b2[1:].rstrip(".") + "."
            if len(other_terms) >= 2:
                medium.append(_make_mcq(
                    subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks, seed=i + 2,
                    question_text=f"How do {term} and {t2} differ in {eff_topic}?",
                    correct=f"{term} handles {body[:70].rstrip('.')}, whereas {t2} handles {b2[:70].rstrip('.')}",
                    distractors=[
                        f"{term} and {t2} have identical definitions and cannot be distinguished",
                        f"{t2} handles {body[:70].rstrip('.')}, whereas {term} handles {b2[:70].rstrip('.')}",
                        f"Neither {term} nor {t2} applies to {eff_topic}",
                    ],
                    explanation=f"{term}: {body_clean} By contrast, {t2}: {b2_clean}",
                ))
            medium.append(_make_tf(
                subject=subject, topic=eff_topic, difficulty="MEDIUM", marks=marks,
                statement=f"In {eff_topic}, the property '{b2.rstrip('.')}' distinguishes {term} rather than {t2}.",
                answer=False,
                explanation=f"That property belongs to {t2}, not {term}.",
            ))
            medium.append(_make_subjective(
                subject=subject, topic=eff_topic, difficulty="MEDIUM", q_type="SHORT_ANSWER", marks=marks,
                question_text=f"Compare {term} and {t2} in {eff_topic}, highlighting one key distinction in their behavior or purpose.",
                expected_answer=f"{term} is characterized by {body.rstrip('.')}. In contrast, {t2} is characterized by {b2.rstrip('.')}.",
                rubric=f"Award marks for accurately defining both {term} and {t2} and articulating their contrast.",
                keywords=f"{term}, {t2}, comparison",
            ))
            medium.append(_make_subjective(
                subject=subject, topic=eff_topic, difficulty="MEDIUM", q_type="PARAGRAPH", marks=marks,
                question_text=f"Explain how {term} and {t2} relate to each other when solving practical problems in {eff_topic}.",
                expected_answer=f"{term} ({body.rstrip('.')}) and {t2} ({b2.rstrip('.')}) play complementary roles in {eff_topic}.",
                rubric=f"Evaluate clear explanation of {term}, {t2}, and practical application.",
                keywords=f"{term}, {t2}, application",
            ))

            # HARD: Analysis & justification combining two concepts
            hard.append(_make_subjective(
                subject=subject, topic=eff_topic, difficulty="HARD", q_type="PARAGRAPH", marks=marks,
                question_text=f"Analyze the trade-offs between {term} and {t2} in {eff_topic}. Determine scenarios where applying one fails or becomes inefficient compared to the other, and justify your reasoning.",
                expected_answer=f"Since {term} involves {body.rstrip('.')} while {t2} involves {b2.rstrip('.')}, selecting the appropriate concept depends on system constraints and structural requirements.",
                rubric=f"Award marks for deep comparative analysis, edge-case scenario, and clear justification.",
                keywords=f"{term}, {t2}, trade-offs, justify, scenario",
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
    primary_topic = active_topics[0] if active_topics else subject
    # Normalize topic label cleanly so awkward PDF headings like "A tree consists" don't leak into questions
    if len(primary_topic.split()) > 4 or primary_topic.lower().startswith(("a tree ", "in other ")):
        if "tree" in cleaned_text.lower():
            primary_topic = "Trees"
        else:
            primary_topic = subject

    tree_bank = _build_tree_candidate_bank(cleaned_text, subject, primary_topic, marks_per_question)
    has_rich_domain_bank = sum(len(v) for v in tree_bank.values()) >= 6
    generic_bank = {"EASY": [], "MEDIUM": [], "HARD": []} if has_rich_domain_bank else _build_generic_candidate_bank(
        cleaned_text, subject, primary_topic, marks_per_question
    )

    bank: Dict[str, List[Dict[str, Any]]] = {}
    for diff_key in ("EASY", "MEDIUM", "HARD"):
        bank[diff_key] = tree_bank[diff_key] + generic_bank[diff_key]

    excluded = {re.sub(r"[^a-z0-9]", "", q.lower()) for q in (exclude_questions or [])}
    allowed_types = list(dict.fromkeys(question_types)) or ["MCQ"]
    slots = _target_difficulty_slots(difficulty, quantity)

    selected: List[Dict[str, Any]] = []
    rejected_count = 0
    warnings: List[str] = []

    def _try_pick(diff_key: str, desired_type: Optional[str]) -> Optional[Dict[str, Any]]:
        nonlocal rejected_count
        pool = bank.get(diff_key, [])
        # Pass 1: exact desired question type
        for cand in pool:
            if desired_type and cand["questionType"] != desired_type:
                continue
            key = re.sub(r"[^a-z0-9]", "", cand["questionText"].lower())
            if key in excluded:
                continue
            ok, _reasons = validate_generated_question(
                cand,
                source_lines=source_lines,
                requested_difficulty=diff_key,
                allowed_topics=(),
            )
            if not ok:
                rejected_count += 1
                continue
            return cand
        return None

    for i, slot_diff in enumerate(slots):
        desired_type = allowed_types[i % len(allowed_types)]
        picked = _try_pick(slot_diff, desired_type)
        if picked is None:
            # Fallback to any allowed requested type at the EXACT same requested difficulty
            for alt_type in allowed_types:
                if alt_type == desired_type:
                    continue
                picked = _try_pick(slot_diff, alt_type)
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

"""Regression & quality tests for Mode B placement question generation and Mode A/B separation."""

from __future__ import annotations

import ast
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if ROOT not in sys.path:
    sys.path.insert(0, ROOT)

from AI.question_generation import extract_document_bytes, generate_questions_from_text
from AI.question_quality import validate_generated_question


def test_quality_gate_rejects_bad_questions():
    bad_mcq = {
        "subject": "Data Structures",
        "topic": "Trees",
        "difficulty": "EASY",
        "questionType": "MCQ",
        "questionText": 'According to the provided material on Trees, which concept best completes the statement: "A ______ may be divided into subtrees"',
        "explanation": 'Derived from source statement: "A tree may be divided into subtrees"',
        "marks": 2,
        "options": [
            {"optionLabel": "A", "optionText": "Node", "isCorrect": False, "sortOrder": 0},
            {"optionLabel": "B", "optionText": "Root", "isCorrect": False, "sortOrder": 1},
            {"optionLabel": "C", "optionText": "into", "isCorrect": False, "sortOrder": 2},
            {"optionLabel": "D", "optionText": "tree", "isCorrect": True, "sortOrder": 3},
        ],
    }
    ok, reasons = validate_generated_question(bad_mcq, requested_difficulty="EASY")
    assert ok is False
    assert any("provided material" in r or "uploaded" in r for r in reasons)
    assert any("fill-in-the-blank" in r for r in reasons)
    assert any("into" in r for r in reasons)

    bad_checkbox = {
        "subject": "Data Structures",
        "topic": "Trees",
        "difficulty": "EASY",
        "questionType": "CHECKBOXES",
        "questionText": 'Select ALL key concepts directly referenced in the following Trees excerpt: "• Subtrees can also be further subdivided into Subtrees"',
        "explanation": "Excerpt test",
        "marks": 2,
        "options": [
            {"optionLabel": "A", "optionText": "Subtrees", "isCorrect": True, "sortOrder": 0},
            {"optionLabel": "B", "optionText": "Tree", "isCorrect": False, "sortOrder": 1},
            {"optionLabel": "C", "optionText": "into", "isCorrect": True, "sortOrder": 2},
            {"optionLabel": "D", "optionText": "Node", "isCorrect": False, "sortOrder": 3},
        ],
    }
    ok2, reasons2 = validate_generated_question(bad_checkbox, requested_difficulty="EASY")
    assert ok2 is False
    assert any("uploaded" in r or "excerpt" in r or "material" in r for r in reasons2)
    assert any("into" in r for r in reasons2)

    bad_hard = {
        "subject": "Data Structures",
        "topic": "Trees",
        "difficulty": "HARD",
        "questionType": "MCQ",
        "questionText": "What is the level of the root node in a binary tree?",
        "explanation": "Root is at level 0.",
        "marks": 2,
        "options": [
            {"optionLabel": "A", "optionText": "Level 0", "isCorrect": True, "sortOrder": 0},
            {"optionLabel": "B", "optionText": "Level 1", "isCorrect": False, "sortOrder": 1},
            {"optionLabel": "C", "optionText": "Level 2", "isCorrect": False, "sortOrder": 2},
            {"optionLabel": "D", "optionText": "Level -1", "isCorrect": False, "sortOrder": 3},
        ],
    }
    ok3, reasons3 = validate_generated_question(bad_hard, requested_difficulty="HARD")
    assert ok3 is False
    assert any("HARD" in r for r in reasons3)


def test_mode_a_and_mode_b_have_zero_cross_imports():
    mode_a_files = ["AI/pdf_question_extractor.py", "AI/document_question_extractor.py", "AI/math_reconstructor.py"]
    mode_b_files = ["AI/question_generation.py", "AI/placement_synthesizer.py", "AI/question_quality.py"]
    mode_a_mods = {os.path.splitext(os.path.basename(p))[0] for p in mode_a_files}
    mode_b_mods = {os.path.splitext(os.path.basename(p))[0] for p in mode_b_files}

    def _imported_names(path: str) -> set[str]:
        with open(os.path.join(ROOT, path), encoding="utf-8") as f:
            tree = ast.parse(f.read(), filename=path)
        names: set[str] = set()
        for node in ast.walk(tree):
            if isinstance(node, ast.Import):
                for alias in node.names:
                    names.add(alias.name.split(".")[-1])
            elif isinstance(node, ast.ImportFrom) and node.module:
                names.add(node.module.split(".")[-1])
        return names

    for fa in mode_a_files:
        overlap = _imported_names(fa) & mode_b_mods
        assert not overlap, f"Mode A file {fa} imports Mode B module(s): {overlap}"
    for fb in mode_b_files:
        overlap = _imported_names(fb) & mode_a_mods
        assert not overlap, f"Mode B file {fb} imports Mode A module(s): {overlap}"


def test_trees_pdf_all_four_difficulties():
    pdf_path = os.path.join(ROOT, r"backend\uploads\study-materials\3d1af0d0-1246-4cb3-b61d-f0ae7715cc67.pdf")
    if not os.path.exists(pdf_path):
        print("Skipping live Trees PDF test (file absent).")
        return
    with open(pdf_path, "rb") as f:
        data = f.read()
    doc = extract_document_bytes("13.Tree Binary Tree General Tree.pptx.pdf", data)
    print(f"Extracted Trees PDF: {doc.pages} pages, {doc.raw_char_count} chars, topics={doc.topics}")

    for diff in ("EASY", "MEDIUM", "HARD", "MIXED"):
        res = generate_questions_from_text(
            doc.cleaned_text,
            subject="Data Structures",
            quantity=10,
            difficulty=diff,
            question_types=["MCQ", "CHECKBOXES", "TRUE_FALSE", "SHORT_ANSWER", "PARAGRAPH"],
            marks_per_question=2,
            topics_filter=["Trees"],
        )
        qs = res["questions"]
        assert len(qs) == 10, f"Expected 10 {diff} questions, got {len(qs)} (warnings={res['warnings']})"
        if diff == "MIXED":
            dist = res["difficultyDistribution"]
            assert dist.get("EASY", 0) >= 2 and dist.get("MEDIUM", 0) >= 2 and dist.get("HARD", 0) >= 2, f"Unbalanced MIXED: {dist}"
        else:
            assert all(q["difficulty"] == diff for q in qs)

        print(f"\n{'=' * 72}")
        print(f"BATCH {diff}: {len(qs)}/10 | dist={res['difficultyDistribution']} | engine={res['qualityReport']['engine']}")
        for idx, q in enumerate(qs, 1):
            ok, errs = validate_generated_question(q, requested_difficulty=diff, allowed_topics=["Trees"])
            assert ok, f"{diff} Q{idx} failed validation: {errs}\n{q}"
            print(f"  [{idx:02d}] ({q['difficulty']}/{q['questionType']}/{q['marks']}m) {q['questionText']}")
            if q["options"]:
                opts_s = " | ".join(
                    f"{o['optionLabel']}: {o['optionText']}{' [CORRECT]' if o['isCorrect'] else ''}"
                    for o in q["options"]
                )
                print(f"       {opts_s}")
            else:
                print(f"       Expected: {(q.get('expectedAnswer') or '')[:120]}")


def test_generic_non_tree_document():
    sample = (
        "Operating Systems Scheduling\n"
        "A process is an executing instance of a program with its own address space and resources.\n"
        "A thread is the smallest unit of CPU execution that shares memory with peer threads in a process.\n"
        "A deadlock is a condition where two or more processes wait indefinitely for resources held by each other.\n"
        "A semaphore is a synchronization primitive using an integer counter to coordinate shared resource access.\n"
        "Context switching is the procedure of saving the state of a running process and restoring another process state.\n"
    )
    res = generate_questions_from_text(
        sample,
        subject="Operating Systems",
        quantity=6,
        difficulty="MIXED",
        question_types=["MCQ", "TRUE_FALSE", "SHORT_ANSWER"],
        marks_per_question=2,
    )
    assert len(res["questions"]) >= 4
    for q in res["questions"]:
        ok, errs = validate_generated_question(q, requested_difficulty="MIXED")
        assert ok, f"Generic OS question failed validation: {errs} -> {q}"
    print(f"\nGENERIC OS DOC: {len(res['questions'])} valid questions | warnings={res['warnings']}")


if __name__ == "__main__":
    test_quality_gate_rejects_bad_questions()
    test_mode_a_and_mode_b_have_zero_cross_imports()
    test_trees_pdf_all_four_difficulties()
    test_generic_non_tree_document()
    print("\nALL MODE B QUALITY & MODE A/B ISOLATION TESTS PASSED!")

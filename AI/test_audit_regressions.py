"""Regression tests for every defect found in the Job 59 (Q588-Q597) audit."""

from __future__ import annotations

from AI.diagram_generation import classify_diagram_type, generate_diagram_for_question
from AI.placement_synthesizer import synthesize_placement_questions
from AI.question_quality import are_questions_concept_duplicates, validate_generated_question


def test_jk_flip_flop_never_receives_and_logic_gate_diagram():
    q_mcq = (
        "In a JK flip-flop characteristic table, which input combination (J, K) produces a "
        "Reset state Q(t + 1) = 0, and which produces a Set state Q(t + 1) = 1?"
    )
    q_chk = "Which input-to-next-state mappings in the JK flip-flop characteristic table are TRUE? (Select all that apply.)"
    assert classify_diagram_type(q_mcq, "Unit III - Sequential Circuits", "Flip-Flop Characteristic Tables") is None
    assert classify_diagram_type(q_chk, "Unit III - Sequential Circuits", "JK Flip-Flop") is None
    assert generate_diagram_for_question(q_mcq, "Unit III - Sequential Circuits", "JK Flip-Flop") is None


def test_theoretical_tree_level_questions_never_attach_corrupt_3_level_diagram():
    q4 = "A binary tree has four levels, numbered 0 through 3, with the root at level 0. What is the maximum possible number of nodes?"
    q5 = "For a binary tree with five levels (numbered 0 through 4, with the root at level 0, so edge-based height is 4 edges), the minimum number of nodes it must contain is 5 (forming a single chain)."
    assert classify_diagram_type(q4, "Tree", "Tree") is None
    assert classify_diagram_type(q5, "Tree", "Tree") is None


def test_conceptual_kcl_kvl_questions_do_not_attach_generic_circuit_diagram():
    q_diff = "How does Kirchhoff Current Law differ from Kirchhoff Voltage Law?"
    q_chk = "When distinguishing Kirchhoff Current Law and Kirchhoff Voltage Law, which statements are technically accurate? (Select all that apply.)"
    assert classify_diagram_type(q_diff, "Kirchhoff's Laws", "Kirchhoff Current Law vs Kirchhoff Voltage Law") is None
    assert classify_diagram_type(q_chk, "Kirchhoff's Laws", "Kirchhoff Current Law vs Kirchhoff Voltage Law") is None
    # Numerical circuit calculation still gets a circuit diagram
    q_calc = "Find the equivalent resistance of a circuit with R1 = 10 Ω, R2 = 20 Ω, and a 12 V source across terminals A-B."
    assert classify_diagram_type(q_calc, "Circuit Analysis", "Ohm's Law") == "circuit"


def test_jk_flip_flop_validator_enforces_canonical_truth_table():
    base_opts = [
        {"optionLabel": "A", "optionText": "J = 0, K = 0 gives Q(t + 1) = Q(t) (No change)", "isCorrect": True, "sortOrder": 0},
        {"optionLabel": "B", "optionText": "J = 1, K = 0 gives Q(t + 1) = 0 (Reset)", "isCorrect": False, "sortOrder": 1},
        {"optionLabel": "C", "optionText": "J = 0, K = 1 gives Q(t + 1) = 0 (Reset)", "isCorrect": True, "sortOrder": 2},
        {"optionLabel": "D", "optionText": "J = 1, K = 1 gives Q(t + 1) = Q'(t) (Complement)", "isCorrect": True, "sortOrder": 3},
    ]
    good_q = {
        "subject": "Unit III - Sequential Circuits",
        "topic": "JK Flip-Flop",
        "difficulty": "MEDIUM",
        "questionType": "CHECKBOXES",
        "questionText": "Which input-to-next-state mappings in the JK flip-flop characteristic table are TRUE? (Select all that apply.)",
        "explanation": "00=No change, 01=Reset, 10=Set, 11=Complement.",
        "marks": 2,
        "options": base_opts,
    }
    ok, reasons = validate_generated_question(good_q, requested_difficulty="MEDIUM")
    assert ok, f"Valid JK question (A,C,D true; B false) should pass: {reasons}"

    # Flipping B (J=1, K=0 -> 0 Reset) to isCorrect=True MUST fail validation!
    bad_opts = [dict(o) for o in base_opts]
    bad_opts[1]["isCorrect"] = True
    bad_opts[2]["isCorrect"] = False
    bad_q = dict(good_q, options=bad_opts)
    ok_bad, reasons_bad = validate_generated_question(bad_q, requested_difficulty="MEDIUM")
    assert not ok_bad
    assert any("JK flip-flop" in r for r in reasons_bad), reasons_bad


def test_five_level_binary_tree_clarifies_height_as_four_edges():
    text = (
        "Binary Trees and Properties\n"
        "A binary tree is a structure where each node has at most two children.\n"
        "The maximum number of nodes in a binary tree of height H is 2^H - 1.\n"
        "The minimum height for N nodes is ceil(log2(N + 1)).\n"
    )
    res = synthesize_placement_questions(
        text,
        subject="Tree",
        quantity=6,
        difficulty="MEDIUM",
        question_types=["TRUE_FALSE"],
        marks_per_question=2,
        active_topics=["Tree"],
        source_lines=text.splitlines(),
    )
    tf_stmts = [q["questionText"] for q in res["questions"] if "five levels" in q["questionText"].lower()]
    assert tf_stmts, f"Expected clarified 5-level TF statement in {res['questions']}"
    stmt = tf_stmts[0]
    assert "4 edges" in stmt and "0 through 4" in stmt and "single chain" in stmt and "5" in stmt


def test_kcl_kvl_medium_wording_avoids_mid_sentence_capital_the():
    text = (
        "Kirchhoff's Laws\n"
        "1. Kirchhoff Current Law\n"
        "The sum of currents entering a junction is equal to the sum of currents leaving the junction.\n"
        "2. Kirchhoff Voltage Law\n"
        "The sum of voltage increases around a closed loop of a circuit is equal to the sum of voltage drops around the loop.\n"
    )
    res = synthesize_placement_questions(
        text,
        subject="Kirchhoff's Laws",
        quantity=4,
        difficulty="MEDIUM",
        question_types=["MCQ", "CHECKBOXES"],
        marks_per_question=2,
        active_topics=["Kirchhoff's Laws"],
        source_lines=text.splitlines(),
    )
    assert res["questions"]
    for q in res["questions"]:
        for o in q.get("options") or []:
            assert "that The sum" not in o["optionText"], o["optionText"]


# --- Job 60 (Q598-Q607) audit regression tests ---


def test_t_and_jk_flip_flop_easy_questions_never_receive_logic_gate_diagram():
    q_jk = "According to the JK flip-flop characteristic table, what is the next state Q(t + 1) when J = 1 and K = 1?"
    q_t = "According to the T flip-flop characteristic table, what happens to the output Q(t + 1) when T = 1?"
    assert classify_diagram_type(q_jk, "Unit III - Sequential Circuits", "JK Flip-Flop") is None
    assert classify_diagram_type(q_t, "Unit III - Sequential Circuits", "T Flip-Flop") is None
    assert generate_diagram_for_question(q_jk, "Unit III - Sequential Circuits", "JK Flip-Flop") is None
    assert generate_diagram_for_question(q_t, "Unit III - Sequential Circuits", "T Flip-Flop") is None


def test_conceptual_kcl_definition_does_not_attach_generic_circuit_diagram():
    q_kcl = "What accurately defines Kirchhoff Current Law?"
    q_pair = "Which statements accurately describe Kirchhoff Current Law and Kirchhoff Voltage Law? (Select all that apply.)"
    assert classify_diagram_type(q_kcl, "Kirchhoff's Laws", "Kirchhoff Current Law") is None
    assert classify_diagram_type(q_pair, "Kirchhoff's Laws", "Kirchhoff Current Law vs Kirchhoff Voltage Law") is None


def test_q601_and_q605_flip_flop_complement_answers_are_exact():
    ff_text = (
        "Table 5.1 Flip-Flop Characteristic Tables\n"
        "JK Flip-Flop\nJ K Q(t+1) Operation\n0 0 Q(t) No change\n0 1 0 Reset\n1 0 1 Set\n1 1 Q'(t) Complement\n"
        "D Flip-Flop\nD Q(t+1) Operation\n0 0 Reset\n1 1 Set\n"
        "T Flip-Flop\nT Q(t+1) Operation\n0 Q(t) No change\n1 Q'(t) Complement\n"
    )
    res = synthesize_placement_questions(
        ff_text,
        subject="Unit III - Sequential Circuits",
        quantity=6,
        difficulty="EASY",
        question_types=["MCQ", "TRUE_FALSE"],
        marks_per_question=2,
        active_topics=["Flip-Flop Characteristic Tables"],
        source_lines=ff_text.splitlines(),
    )
    jk_q = next(q for q in res["questions"] if "J = 1 and K = 1" in q["questionText"])
    jk_correct = [o["optionText"] for o in jk_q["options"] if o["isCorrect"]]
    assert jk_correct == ["Q'(t) (Complement)"]

    t_q = next(q for q in res["questions"] if "when T = 1" in q["questionText"])
    t_correct = [o["optionText"] for o in t_q["options"] if o["isCorrect"]]
    assert t_correct == ["Q'(t) (Complement)"]


def test_q604_kcl_kvl_checkboxes_mark_only_accurate_definitions_true():
    q604 = {
        "subject": "Kirchhoff's Laws",
        "topic": "Kirchhoff Current Law vs Kirchhoff Voltage Law",
        "difficulty": "EASY",
        "questionType": "CHECKBOXES",
        "questionText": "Which statements accurately describe Kirchhoff Current Law and Kirchhoff Voltage Law? (Select all that apply.)",
        "marks": 2,
        "options": [
            {"optionLabel": "A", "optionText": "Kirchhoff Current Law: The sum of voltage increases around a closed loop of a circuit is equal to the sum of voltage drops around the loop.", "isCorrect": False, "sortOrder": 0},
            {"optionLabel": "B", "optionText": "Kirchhoff Voltage Law: The sum of currents entering a junction is equal to the sum of currents leaving the junction.", "isCorrect": False, "sortOrder": 1},
            {"optionLabel": "C", "optionText": "Kirchhoff Current Law: The sum of currents entering a junction is equal to the sum of currents leaving the junction.", "isCorrect": True, "sortOrder": 2},
            {"optionLabel": "D", "optionText": "Kirchhoff Voltage Law: The sum of voltage increases around a closed loop of a circuit is equal to the sum of voltage drops around the loop.", "isCorrect": True, "sortOrder": 3},
        ],
    }
    ok, reasons = validate_generated_question(q604, requested_difficulty="EASY")
    assert ok, f"Q604 (C and D true) should validate cleanly: {reasons}"

    # Swapping C/D false and A/B true MUST be rejected by KCL/KVL validator
    bad_opts = [dict(o, isCorrect=not o["isCorrect"]) for o in q604["options"]]
    ok_bad, reasons_bad = validate_generated_question(dict(q604, options=bad_opts), requested_difficulty="EASY")
    assert not ok_bad
    assert any("KCL and KVL" in r for r in reasons_bad), reasons_bad


def test_q598_and_q606_cross_type_concept_duplicate_is_detected_and_avoided():
    q598 = {
        "topic": "multilinked list",
        "questionType": "MCQ",
        "questionText": "What accurately defines multilinked list?",
        "options": [
            {"optionLabel": "A", "optionText": "A list where each node maintains only a single linear key ordering", "isCorrect": False},
            {"optionLabel": "B", "optionText": "A list with exactly one logical key sequence", "isCorrect": False},
            {"optionLabel": "C", "optionText": "A list with two or more logical key sequences.", "isCorrect": True},
            {"optionLabel": "D", "optionText": "A list in which every additional ordering requires storing a separate duplicated copy of the data", "isCorrect": False},
        ],
    }
    q606 = {
        "topic": "multilinked list",
        "questionType": "TRUE_FALSE",
        "questionText": "multilinked list is accurately characterized as: A list with two or more logical key sequences.",
        "correctBooleanAnswer": True,
        "options": [
            {"optionLabel": "True", "optionText": "True", "isCorrect": True},
            {"optionLabel": "False", "optionText": "False", "isCorrect": False},
        ],
    }
    assert are_questions_concept_duplicates(q598, q606)

    # Distinct algorithm question must NOT be flagged as duplicate
    q_other = {
        "topic": "Insert At End",
        "questionType": "TRUE_FALSE",
        "questionText": "The algorithm InsertAtEnd(sList,data) branches on the non-empty structure case (sList != NULL).",
        "correctBooleanAnswer": True,
        "options": [
            {"optionLabel": "True", "optionText": "True", "isCorrect": True},
            {"optionLabel": "False", "optionText": "False", "isCorrect": False},
        ],
    }
    assert not are_questions_concept_duplicates(q598, q_other)

    # End-to-end on real CDLL PDF: 3 EASY questions (MCQ, CHECKBOXES, TRUE_FALSE) must NOT duplicate multilinked list
    from pathlib import Path
    from AI.question_generation import extract_document_bytes

    pdf_path = Path("backend/uploads/study-materials/fc985a60-0862-4dbd-911f-dca74d19c135.pdf")
    if pdf_path.exists():
        doc = extract_document_bytes(pdf_path.name, pdf_path.read_bytes())
        res = synthesize_placement_questions(
            doc.cleaned_text,
            subject="Multilinked Lists",
            quantity=3,
            difficulty="EASY",
            question_types=["MCQ", "CHECKBOXES", "TRUE_FALSE"],
            marks_per_question=2,
            active_topics=doc.topics,
            source_lines=doc.cleaned_text.splitlines(),
        )
        qs = res["questions"]
        assert len(qs) == 3, f"Expected 3 questions, got {len(qs)}"
        for i in range(len(qs)):
            for j in range(i + 1, len(qs)):
                assert not are_questions_concept_duplicates(qs[i], qs[j]), (
                    f"Duplicate concepts selected: {qs[i]['questionText']!r} vs {qs[j]['questionText']!r}"
                )

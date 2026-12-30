"""Tests for multi-document study material generation and face identity verification checks."""

from __future__ import annotations

import io
import cv2
import docx
import numpy as np
import openpyxl
from fastapi.testclient import TestClient

from AI.api import app
from AI.face_identity import face_identity_health, verify_face_identity
from AI.question_generation import extract_document_bytes, generate_questions_from_documents


def _make_docx_bytes(paragraphs: list[str]) -> bytes:
    d = docx.Document()
    for p in paragraphs:
        d.add_paragraph(p)
    buf = io.BytesIO()
    d.save(buf)
    return buf.getvalue()


def _make_xlsx_bytes(rows: list[list[str]]) -> bytes:
    wb = openpyxl.Workbook()
    ws = wb.active
    for r in rows:
        ws.append(r)
    buf = io.BytesIO()
    wb.save(buf)
    return buf.getvalue()


def test_multi_document_combined_generation_and_partial_failure_resilience():
    doc1 = _make_docx_bytes([
        "Operating Systems CPU Scheduling",
        "A process is an executing instance of a program with its own address space and resources.",
        "A thread is the smallest unit of CPU execution that shares memory with peer threads in a process.",
        "A deadlock is a condition where two or more processes wait indefinitely for resources held by each other.",
        "A semaphore is a synchronization primitive using an integer counter to coordinate shared resource access.",
    ])
    doc2 = (
        "Database Normalization and Transactions\n"
        "A primary key is a unique identifier column for each record in a relational database table.\n"
        "A foreign key is a relational attribute that references the primary key of another table.\n"
        "A transaction is a logical unit of database work that satisfies ACID reliability guarantees.\n"
        "Normalization is a schema design technique that eliminates redundancy and update anomalies.\n"
    ).encode("utf-8")
    doc3 = (
        "Computer Networks Transport Layer\n"
        "A router is a network layer device that forwards packets between distinct IP subnets.\n"
        "A firewall is a security system that monitors and controls incoming and outgoing network traffic.\n"
        "A protocol is a formal set of rules governing communication between networked computing devices.\n"
        "A socket is a software endpoint defined by an IP address and a transport port number.\n"
    ).encode("utf-8")
    doc4 = _make_xlsx_bytes([
        ["Concept", "Description"],
        ["Hash Table", "A hash table is a data structure that maps keys to buckets for constant average lookup time."],
        ["Stack", "A stack is a linear LIFO data structure supporting push and pop operations at the top element."],
        ["Queue", "A queue is a linear FIFO data structure supporting enqueue at the rear and dequeue at the front."],
        ["Graph", "A graph is a non-linear data structure composed of vertices connected by directed or undirected edges."],
    ])
    corrupt_doc = b""

    # Direct library test with 4 valid docs
    extracted = [
        extract_document_bytes("Unit1_OS.docx", doc1),
        extract_document_bytes("Unit2_DBMS.txt", doc2),
        extract_document_bytes("Unit3_Networks.txt", doc3),
        extract_document_bytes("Unit4_DSA.xlsx", doc4),
    ]
    res = generate_questions_from_documents(
        extracted,
        subject="Computer Science",
        quantity=5,
        difficulty="MIXED",
        question_types=["MCQ", "TRUE_FALSE", "SHORT_ANSWER"],
        marks_per_question=1,
    )
    assert len(res["questions"]) >= 3
    stems = [q["questionText"] for q in res["questions"]]
    assert len(stems) == len(set(stems))
    for q in res["questions"]:
        assert q.get("sourceDocument") in {
            "Unit1_OS.docx", "Unit2_DBMS.txt", "Unit3_Networks.txt", "Unit4_DSA.xlsx"
        }
        # Never leak internal filenames into student-facing question text
        for fn in ("Unit1_OS.docx", "Unit2_DBMS.txt", "Unit3_Networks.txt", "Unit4_DSA.xlsx"):
            assert fn not in q["questionText"]

    # FastAPI endpoint test: 4 valid + 1 empty corrupt file MUST NOT fail the 4 valid files
    client = TestClient(app)
    resp = client.post(
        "/v1/questions/generate-sync",
        data={
            "subject": "Computer Science",
            "quantity": "5",
            "difficulty": "MIXED",
            "questionTypes": "MCQ,TRUE_FALSE,SHORT_ANSWER",
            "marksPerQuestion": "1",
        },
        files=[
            ("files", ("Unit1_OS.docx", doc1, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")),
            ("files", ("Unit2_DBMS.txt", doc2, "text/plain")),
            ("files", ("Unit3_Networks.txt", doc3, "text/plain")),
            ("files", ("Unit4_DSA.xlsx", doc4, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")),
            ("files", ("CorruptEmpty.txt", corrupt_doc, "text/plain")),
        ],
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert len(body["documents"]) == 5
    statuses = {d["filename"]: d["status"] for d in body["documents"]}
    assert statuses["Unit1_OS.docx"] == "EXTRACTED"
    assert statuses["Unit2_DBMS.txt"] == "EXTRACTED"
    assert statuses["Unit3_Networks.txt"] == "EXTRACTED"
    assert statuses["Unit4_DSA.xlsx"] == "EXTRACTED"
    assert statuses["CorruptEmpty.txt"] == "FAILED"
    assert len(body["failedDocuments"]) == 1
    assert any("CorruptEmpty.txt" in w for w in body.get("warnings", []))


def test_face_identity_quality_and_honest_health_reporting():
    health = face_identity_health()
    assert health["ready"] is True
    assert health["engine"] == "OPENCV_SFACE_ONNX"
    assert health["sfaceModelsPresent"] is True

    dark = np.zeros((240, 240, 3), dtype=np.uint8)
    _, dark_jpg = cv2.imencode(".jpg", dark)
    assert verify_face_identity(dark_jpg.tobytes(), dark_jpg.tobytes())["status"] == "POOR_LIGHTING"

    bright = np.full((240, 240, 3), 252, dtype=np.uint8)
    _, bright_jpg = cv2.imencode(".jpg", bright)
    assert verify_face_identity(bright_jpg.tobytes(), bright_jpg.tobytes())["status"] == "POOR_LIGHTING"

    # Blurry image with pattern -> NO_FACE or POOR_LIGHTING (blur check runs on cropped face region)
    pattern = np.random.randint(0, 255, (240, 240, 3), dtype=np.uint8)
    blurry = cv2.GaussianBlur(pattern, (41, 41), 15)
    _, blurry_jpg = cv2.imencode(".jpg", blurry)
    res_blur = verify_face_identity(blurry_jpg.tobytes(), blurry_jpg.tobytes())
    assert res_blur["matched"] is False
    assert res_blur["status"] in ("BLURRY", "POOR_LIGHTING", "NO_FACE", "INVALID_REFERENCE")

    # Random high-contrast noise (no face)
    noise = np.random.randint(0, 255, (240, 240, 3), dtype=np.uint8)
    _, noise_jpg = cv2.imencode(".jpg", noise)
    res_noise = verify_face_identity(noise_jpg.tobytes(), noise_jpg.tobytes())
    assert res_noise["matched"] is False
    assert res_noise["status"] == "INVALID_REFERENCE"


def test_three_documents_balanced_distribution_and_exact_source_attribution():
    """Verify 3 distinct subjects (including Binary Tree) get balanced 3-3-3 allocation
    with zero monopolization by the tree bank and exact sourceDocumentId/sourceDocument attribution."""
    cdll_bytes = (
        "Circular Doubly Linked List\n"
        "A Circular Doubly Linked List is a linked list where the last node points forward to the first node and the first points backward to the last.\n"
        "A Head Pointer is a reference variable that stores the memory address of the first node in a circular doubly linked list.\n"
        "A Previous Link is a node pointer field that stores the address of the immediately preceding node for backward traversal.\n"
        "A Next Link is a node pointer field that stores the address of the immediately following node for forward traversal.\n"
        "A Traversal Operation is a sequential visit of every node starting at head and stopping once the head pointer is reached again.\n"
        "A Node Deletion is a removal step that reconnects the predecessor next pointer and successor previous pointer before freeing memory.\n"
    ).encode("utf-8")

    tree_bytes = (
        "Trees and Binary Trees\n"
        "A binary tree is a hierarchical structure where every node has at most two subtrees called left and right.\n"
        "The root node has an indegree of 0 while every other non-root node has an indegree of 1.\n"
        "A leaf node has an outdegree of 0 and no children, whereas internal nodes have both parent and children.\n"
        "Siblings are nodes that share the same immediate parent and sit at the same level.\n"
        "The maximum number of nodes in a binary tree of height H is 2^H - 1.\n"
        "Preorder, inorder, and postorder are depth-first traversals; breadth-first uses a queue.\n"
        "A balanced binary tree restricts every node balance factor HL - HR to -1, 0, or +1.\n"
    ).encode("utf-8")

    kirchhoff_bytes = (
        "Kirchhoff Circuit Laws\n"
        "Kirchhoff Current Law states that the algebraic sum of currents entering and leaving any electrical node is zero.\n"
        "Kirchhoff Voltage Law states that the algebraic sum of all potential differences around any closed circuit loop is zero.\n"
        "An Electrical Node is a junction point where two or more circuit branches connect together.\n"
        "A Closed Loop is a continuous conducting path that starts and ends at the same circuit node without repeating intermediate nodes.\n"
        "Charge Conservation is the physical principle ensuring that electrical charge cannot accumulate indefinitely at a junction.\n"
        "Energy Conservation is the physical principle ensuring that total voltage rises equal total voltage drops around a loop.\n"
    ).encode("utf-8")

    client = TestClient(app)

    # 1. Pre-generation coverage plan endpoint must report 3-3-3 across 3 eligible docs
    plan_resp = client.post(
        "/v1/questions/coverage-plan",
        data={"quantity": "9", "difficulty": "MIXED"},
        files=[
            ("files", ("cdll_notes.txt", cdll_bytes, "text/plain")),
            ("files", ("binary_trees.txt", tree_bytes, "text/plain")),
            ("files", ("kirchhoff_laws.txt", kirchhoff_bytes, "text/plain")),
        ],
    )
    assert plan_resp.status_code == 200, plan_resp.text
    plan_body = plan_resp.json()
    assert plan_body["eligibleCount"] == 3
    assert plan_body["failedCount"] == 0
    planned_by_name = {d["filename"]: d["plannedQuestions"] for d in plan_body["documents"]}
    assert planned_by_name == {
        "cdll_notes.txt": 3,
        "binary_trees.txt": 3,
        "kirchhoff_laws.txt": 3,
    }

    # 2. Actual generation must draw from ALL 3 documents and never misattribute questions
    gen_resp = client.post(
        "/v1/questions/generate-sync",
        data={
            "subject": "Multi-Document Assessment",
            "quantity": "9",
            "difficulty": "MIXED",
            "questionTypes": "MCQ,TRUE_FALSE,SHORT_ANSWER",
            "marksPerQuestion": "2",
        },
        files=[
            ("files", ("cdll_notes.txt", cdll_bytes, "text/plain")),
            ("files", ("binary_trees.txt", tree_bytes, "text/plain")),
            ("files", ("kirchhoff_laws.txt", kirchhoff_bytes, "text/plain")),
        ],
    )
    assert gen_resp.status_code == 200, gen_resp.text
    body = gen_resp.json()
    dist = body["distributionSummary"]
    assert dist["cdll_notes.txt"] >= 2, f"Expected CDLL coverage, got {dist}"
    assert dist["binary_trees.txt"] >= 2, f"Expected Tree coverage, got {dist}"
    assert dist["kirchhoff_laws.txt"] >= 2, f"Expected Kirchhoff coverage, got {dist}"
    # No single document may monopolize the generation
    assert max(dist.values()) <= 5, f"One document monopolized generation: {dist}"

    # Verify exact source attribution matches the question content
    for q in body["questions"]:
        src = q["sourceDocument"]
        txt = (q["questionText"] + " " + (q.get("explanation") or "")).lower()
        assert q.get("sourceDocumentId") in ("doc-1", "doc-2", "doc-3")
        assert q.get("sourceChunkRef")
        if src == "cdll_notes.txt":
            assert any(k in txt for k in ("linked list", "head pointer", "previous link", "next link", "traversal", "deletion"))
            assert "kirchhoff" not in txt
        elif src == "binary_trees.txt":
            assert any(k in txt for k in ("tree", "root", "leaf", "sibling", "indegree", "outdegree", "balance", "height", "preorder", "inorder", "postorder"))
            assert "kirchhoff" not in txt
        elif src == "kirchhoff_laws.txt":
            assert any(k in txt for k in ("kirchhoff", "node", "loop", "charge", "energy", "voltage", "current"))
            assert "binary tree" not in txt

    # Ensure zero duplicate stems
    stems = [q["questionText"] for q in body["questions"]]
    assert len(stems) == len(set(stems))


def test_single_document_and_insufficient_material_do_not_fabricate():
    # 1. Under 15 words fails extraction cleanly
    too_short = b"Short header only.\nJust a tiny line with very few words for testing."
    try:
        extract_document_bytes("too_short.txt", too_short)
        assert False, "Expected DocumentExtractionError for tiny unreadable file"
    except ValueError:
        pass

    # 2. Over 15 words but zero grounded definitions refuses to fabricate unsupported questions
    filler = (
        "Administrative notice regarding tomorrow morning campus meeting.\n"
        "Please arrive ten minutes early at the main auditorium hall with your attendance sheet.\n"
        "Refreshments will be arranged outside after the general session concludes smoothly.\n"
    ).encode("utf-8")
    extracted = extract_document_bytes("filler.txt", filler)
    try:
        generate_questions_from_documents([extracted], subject="Test", quantity=5, difficulty="EASY", question_types=["MCQ"])
        assert False, "Expected DocumentExtractionError when source material has insufficient grounded concepts"
    except ValueError:
        pass

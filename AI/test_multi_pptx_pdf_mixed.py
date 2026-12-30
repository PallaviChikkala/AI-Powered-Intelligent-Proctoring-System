"""End-to-end tests for multi-document Mode B question generation with real PDF, PPTX, DOCX, and TXT files."""

from __future__ import annotations

import io
import zipfile
from xml.sax.saxutils import escape

import docx
import pymupdf as fitz
from fastapi.testclient import TestClient

from AI.api import app


def _make_pptx_bytes(slides: list[list[str]], notes: list[str] | None = None) -> bytes:
    """Create a valid minimal OOXML .pptx archive in memory with slides and optional speaker notes."""
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr(
            "[Content_Types].xml",
            '<?xml version="1.0" encoding="UTF-8"?>'
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '</Types>',
        )
        for idx, lines in enumerate(slides, start=1):
            paras = "".join(
                f"<a:p><a:r><a:t>{escape(ln)}</a:t></a:r></a:p>" for ln in lines
            )
            slide_xml = (
                '<?xml version="1.0" encoding="UTF-8"?>'
                '<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" '
                'xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">'
                f"<p:cSld><p:spTree><p:sp><p:txBody>{paras}</p:txBody></p:sp></p:spTree></p:cSld>"
                "</p:sld>"
            )
            zf.writestr(f"ppt/slides/slide{idx}.xml", slide_xml)
        for idx, note_text in enumerate(notes or [], start=1):
            note_xml = (
                '<?xml version="1.0" encoding="UTF-8"?>'
                '<p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" '
                'xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">'
                f"<p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:t>{escape(note_text)}</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld>"
                "</p:notes>"
            )
            zf.writestr(f"ppt/notesSlides/notesSlide{idx}.xml", note_xml)
    return buf.getvalue()


def _make_pdf_bytes(lines: list[str]) -> bytes:
    doc = fitz.open()
    page = doc.new_page()
    y = 72
    for ln in lines:
        page.insert_text((50, y), ln, fontsize=11)
        y += 20
    data = doc.tobytes()
    doc.close()
    return data


def _make_docx_bytes(lines: list[str]) -> bytes:
    d = docx.Document()
    for ln in lines:
        d.add_paragraph(ln)
    buf = io.BytesIO()
    d.save(buf)
    return buf.getvalue()


CDLL_LINES = [
    "Circular Doubly Linked List Overview",
    "A Circular Doubly Linked List is a linked list where the last node points forward to the first node and the first points backward to the last.",
    "A Head Pointer is a reference variable storing the memory address of the first node in a circular doubly linked list.",
    "A Previous Link is a node field storing the address of the immediately preceding node for reverse traversal.",
    "A Next Link is a node field storing the address of the immediately following node for forward traversal.",
    "A Node Deletion is a removal step that updates predecessor next pointer and successor previous pointer safely.",
    "A Traversal Operation is a sequential visit starting at head and stopping when returning to the head pointer.",
]

TREE_LINES = [
    "Binary Trees and General Trees",
    "A binary tree is a hierarchical structure where every node has at most two subtrees called left and right.",
    "The root node has an indegree of 0 while every other non-root node has an indegree of 1.",
    "A leaf node has an outdegree of 0 and no children, whereas internal nodes have both parent and children.",
    "Siblings are nodes that share the same immediate parent and lie at the same level.",
    "The maximum number of nodes in a binary tree of height H is 2^H - 1.",
    "Preorder, inorder, and postorder are depth-first traversals; breadth-first traversal uses a queue.",
    "A balanced binary tree restricts every node balance factor HL - HR to -1, 0, or +1.",
]

KIRCHHOFF_LINES = [
    "Kirchhoff Circuit Laws",
    "Kirchhoff Current Law states that the algebraic sum of currents entering and leaving any electrical node is zero.",
    "Kirchhoff Voltage Law states that the algebraic sum of all potential differences around any closed circuit loop is zero.",
    "An Electrical Node is a junction point where two or more circuit branches connect together.",
    "A Closed Loop is a continuous conducting path starting and ending at the same node without repeating intermediate nodes.",
    "Charge Conservation is the physical principle ensuring that electrical charge cannot accumulate at a junction.",
    "Energy Conservation is the physical principle ensuring that total voltage rises equal total voltage drops around a loop.",
]

OS_LINES = [
    "Operating Systems Processes and Deadlocks",
    "A process is an executing instance of a program with its own isolated virtual address space.",
    "A thread is the smallest unit of CPU execution sharing memory with sibling threads in a process.",
    "A deadlock is a blocked state where processes wait indefinitely for resources held by each other.",
    "A semaphore is a synchronization primitive using an integer counter to coordinate shared resource access.",
    "A context switch is the kernel mechanism that saves CPU state for one process and restores another.",
]


def test_three_pdfs_generate_balanced_questions_with_exact_attribution():
    client = TestClient(app)
    pdf1 = _make_pdf_bytes(CDLL_LINES)
    pdf2 = _make_pdf_bytes(TREE_LINES)
    pdf3 = _make_pdf_bytes(KIRCHHOFF_LINES)

    resp = client.post(
        "/v1/questions/generate-sync",
        data={
            "subject": "Multi-Document Assessment",
            "quantity": "9",
            "difficulty": "MIXED",
            "questionTypes": "MCQ,TRUE_FALSE,SHORT_ANSWER",
            "marksPerQuestion": "2",
        },
        files=[
            ("files", ("Unit1_CDLL.pdf", pdf1, "application/pdf")),
            ("files", ("Unit2_Trees.pdf", pdf2, "application/pdf")),
            ("files", ("Unit3_Kirchhoff.pdf", pdf3, "application/pdf")),
        ],
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    dist = body["distributionSummary"]
    assert dist["Unit1_CDLL.pdf"] >= 2
    assert dist["Unit2_Trees.pdf"] >= 2
    assert dist["Unit3_Kirchhoff.pdf"] >= 2
    assert len(body["questions"]) == len({q["questionText"] for q in body["questions"]})
    assert all(q.get("sourceDocument") in dist for q in body["questions"])
    assert all(q.get("sourceDocumentId") and q.get("sourceChunkRef") for q in body["questions"])


def test_multiple_pptx_plus_pdf_docx_txt_mixed_and_partial_failure():
    client = TestClient(app)
    pptx_cdll = _make_pptx_bytes([CDLL_LINES[:4], CDLL_LINES[4:]], notes=["Speaker note confirming circular pointer links."])
    pptx_tree = _make_pptx_bytes([TREE_LINES[:4], TREE_LINES[4:]])
    pdf_kirch = _make_pdf_bytes(KIRCHHOFF_LINES)
    docx_os = _make_docx_bytes(OS_LINES)
    txt_net = (
        "Computer Networks Basics\n"
        "A router is a network layer device forwarding packets between distinct IP subnets.\n"
        "A firewall is a security system monitoring and filtering incoming and outgoing network traffic.\n"
        "A protocol is a formal set of rules governing communication between networked computing devices.\n"
        "A socket is a software endpoint identified by an IP address and a transport port number.\n"
    ).encode("utf-8")
    corrupt_pptx = b"not-a-valid-pptx-zip"

    # 1. Coverage plan preview supports PPTX + PDF + DOCX + TXT + corrupt PPTX cleanly
    plan_resp = client.post(
        "/v1/questions/coverage-plan",
        data={"quantity": "10", "difficulty": "MIXED"},
        files=[
            ("files", ("12.DS Linear List-CDLL.pptx", pptx_cdll, "application/vnd.openxmlformats-officedocument.presentationml.presentation")),
            ("files", ("13.Tree-Binary Tree-General Tree.pptx", pptx_tree, "application/vnd.openxmlformats-officedocument.presentationml.presentation")),
            ("files", ("Kirchhoff Law.pdf", pdf_kirch, "application/pdf")),
            ("files", ("OS_Notes.docx", docx_os, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")),
            ("files", ("Networks.txt", txt_net, "text/plain")),
            ("files", ("BrokenDeck.pptx", corrupt_pptx, "application/vnd.openxmlformats-officedocument.presentationml.presentation")),
        ],
    )
    assert plan_resp.status_code == 200, plan_resp.text
    plan = plan_resp.json()
    assert plan["eligibleCount"] == 5
    assert plan["failedCount"] == 1
    assert sum(d["plannedQuestions"] for d in plan["documents"] if d["status"] == "EXTRACTED") == 10

    # 2. Full generation processes ALL 5 valid docs and reports the 1 corrupt PPTX without failing
    gen_resp = client.post(
        "/v1/questions/generate-sync",
        data={
            "subject": "Mixed Format Placement Assessment",
            "quantity": "10",
            "difficulty": "MIXED",
            "questionTypes": "MCQ,TRUE_FALSE,SHORT_ANSWER",
            "marksPerQuestion": "2",
        },
        files=[
            ("files", ("12.DS Linear List-CDLL.pptx", pptx_cdll, "application/vnd.openxmlformats-officedocument.presentationml.presentation")),
            ("files", ("13.Tree-Binary Tree-General Tree.pptx", pptx_tree, "application/vnd.openxmlformats-officedocument.presentationml.presentation")),
            ("files", ("Kirchhoff Law.pdf", pdf_kirch, "application/pdf")),
            ("files", ("OS_Notes.docx", docx_os, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")),
            ("files", ("Networks.txt", txt_net, "text/plain")),
            ("files", ("BrokenDeck.pptx", corrupt_pptx, "application/vnd.openxmlformats-officedocument.presentationml.presentation")),
        ],
    )
    assert gen_resp.status_code == 200, gen_resp.text
    body = gen_resp.json()
    statuses = {d["filename"]: d["status"] for d in body["documents"]}
    assert statuses["12.DS Linear List-CDLL.pptx"] == "EXTRACTED"
    assert statuses["13.Tree-Binary Tree-General Tree.pptx"] == "EXTRACTED"
    assert statuses["Kirchhoff Law.pdf"] == "EXTRACTED"
    assert statuses["OS_Notes.docx"] == "EXTRACTED"
    assert statuses["Networks.txt"] == "EXTRACTED"
    assert statuses["BrokenDeck.pptx"] == "FAILED"
    assert len(body["failedDocuments"]) == 1
    # Every valid document contributed at least 1 question
    dist = body["distributionSummary"]
    for valid_name in (
        "12.DS Linear List-CDLL.pptx",
        "13.Tree-Binary Tree-General Tree.pptx",
        "Kirchhoff Law.pdf",
        "OS_Notes.docx",
        "Networks.txt",
    ):
        assert dist.get(valid_name, 0) >= 1, f"Document {valid_name} was ignored! dist={dist}"


def test_all_failed_uploads_return_meaningful_error():
    client = TestClient(app)
    resp = client.post(
        "/v1/questions/generate-sync",
        data={"subject": "Empty Test", "quantity": "5"},
        files=[
            ("files", ("empty.txt", b"", "text/plain")),
            ("files", ("broken.pptx", b"garbage", "application/vnd.openxmlformats-officedocument.presentationml.presentation")),
        ],
    )
    assert resp.status_code == 422
    detail = resp.json().get("detail", "")
    assert "empty.txt" in detail and "broken.pptx" in detail


def test_real_slide_style_pdfs_balance_2_2_2_across_all_difficulties_and_types():
    """Regression test for real lecture-slide PDFs containing course headers, pseudocode, and multi-line laws."""
    client = TestClient(app)

    cdll_slides_pdf = _make_pdf_bytes([
        "CSE103R01 -DATA STRUCTURES",
        "Dr.Example.Faculty/SoC/INSTITUTE",
        "Data Structures: A Pseudocode Approach with C",
        "Insert at Beginning",
        "8/19/2026",
        "Algo InsertAtBeg(sList,data)",
        "1. Allocate newnode",
        "2. newnode->plink=newnode",
        "3. newnode->slink=newnode",
        "4. if(sList!=NULL)",
        "5. Return true",
        "Insert After Specific Data",
        "Algorithm InsertAfterSpecificData(sList,data,datain)",
        "1. if(sList==NULL)",
        "2. return false",
        "3. temp=sList",
        "4. Loop(temp->slink!=sList && temp->data!=data)",
        "5. Allocate newnode",
        "6. return true",
        "Delete At End",
        "Algorithm DeleteAtEnd(sList,dataout)",
        "1. if(sList==NULL)",
        "2. return false",
        "3. if(sList->slink==sList)",
        "4. delete sList",
        "5. sList=NULL",
        "6. return true",
        "Multilinked Lists",
        "A multilinked list is a list with two or more logical key sequences.",
    ])

    tree_slides_pdf = _make_pdf_bytes(TREE_LINES)

    circuit_slides_pdf = _make_pdf_bytes([
        "1 of 9",
        "LABORATORY ELECTRONICS I",
        "Circuit Laws",
        "1. First Conservation Law",
        "The sum of currents entering a junction is equal to the sum of currents leaving the junction.",
        "2. Second Conservation Law",
        "The sum of voltage increases around a closed loop of a circuit is equal to the sum of voltage drops around the loop.",
        "• Branch Method",
        "Label a current through each branch of the circuit and set up independent junction and loop equations.",
        "• Loop Current Method",
        "Label a current around each independent loop of the circuit counting all currents in each element.",
        "Series Resistors",
        "In series the same current flows through all elements in the single conducting path.",
        "Equivalent Source Theorem",
        "Any linear circuit of batteries and resistors can be reduced to one voltage source and one resistor in series.",
        "Procedure",
        "1. Find the open-circuit voltage with no external load attached.",
        "2. Find the short-circuit current flowing through an external short.",
        "3. Find the equivalent resistance as the ratio of open-circuit voltage to short-circuit current.",
    ])

    for diff in ("EASY", "MEDIUM", "HARD", "MIXED"):
        for qtypes in ("MCQ", "MCQ,CHECKBOXES,TRUE_FALSE,SHORT_ANSWER"):
            resp = client.post(
                "/v1/questions/generate-sync",
                data={
                    "subject": "Engineering",
                    "quantity": "6",
                    "difficulty": diff,
                    "questionTypes": qtypes,
                    "marksPerQuestion": "2",
                },
                files=[
                    ("files", ("slides_list.pdf", cdll_slides_pdf, "application/pdf")),
                    ("files", ("slides_tree.pdf", tree_slides_pdf, "application/pdf")),
                    ("files", ("slides_circuits.pdf", circuit_slides_pdf, "application/pdf")),
                ],
            )
            assert resp.status_code == 200, f"{diff}/{qtypes}: {resp.text}"
            body = resp.json()
            dist = body["distributionSummary"]
            assert dist == {
                "slides_list.pdf": 2,
                "slides_tree.pdf": 2,
                "slides_circuits.pdf": 2,
            }, f"Unbalanced distribution for {diff}/{qtypes}: {dist}"
            for q in body["questions"]:
                txt = q["questionText"]
                assert "CSE103R01" not in txt
                assert "LABORATORY ELECTRONICS" not in txt
                assert "Dr.Example" not in txt
                assert "Pseudocode Approach" not in txt
                assert q["sourceDocument"] in dist

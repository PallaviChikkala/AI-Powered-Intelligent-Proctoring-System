"""Tests for FastAPI document processing, multi-type question generation, and ID card quality checks."""

from __future__ import annotations

import io
import unittest

import cv2
import docx
import numpy as np
from fastapi.testclient import TestClient

from AI.api import analyze_id_card_image, app
from AI.question_generation import (
    DocumentExtractionError,
    extract_document_bytes,
    generate_questions_from_text,
)


class TestFastApiQuestionAndIdService(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.client = TestClient(app)

    def _sample_docx_bytes(self) -> bytes:
        d = docx.Document()
        d.add_heading("Distributed Systems Fundamentals", level=1)
        d.add_paragraph(
            "Consensus algorithms allow distributed nodes to agree on shared state despite network partitions. "
            "Raft decomposes consensus into leader election, log replication, and safety guarantees."
        )
        d.add_paragraph(
            "Two-Phase Commit coordinates atomic distributed transactions across multiple resource managers. "
            "Sharding partitions large datasets horizontally across independent database instances."
        )
        buf = io.BytesIO()
        d.save(buf)
        return buf.getvalue()

    def test_extract_docx_and_txt_multi_doc_generation(self) -> None:
        docx_bytes = self._sample_docx_bytes()
        txt_bytes = (
            b"Database Indexing and Normalization\n"
            b"B-Tree indexes accelerate range queries and sorted lookups in relational databases.\n"
            b"Third Normal Form eliminates transitive functional dependencies between non-key attributes.\n"
        )
        extracted_docx = extract_document_bytes("notes.docx", docx_bytes)
        extracted_txt = extract_document_bytes("db.txt", txt_bytes)
        self.assertEqual(extracted_docx.source_type, "DOCX")
        self.assertEqual(extracted_txt.source_type, "TXT")

        res = self.client.post(
            "/v1/questions/generate-sync",
            files=[
                ("files", ("notes.docx", docx_bytes, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")),
                ("files", ("db.txt", txt_bytes, "text/plain")),
            ],
            data={
                "subject": "Core CS",
                "quantity": "5",
                "difficulty": "MIXED",
                "questionTypes": "MCQ,CHECKBOXES,TRUE_FALSE,SHORT_ANSWER,PARAGRAPH",
                "marksPerQuestion": "3",
            },
        )
        self.assertEqual(res.status_code, 200, res.text)
        body = res.json()
        self.assertEqual(len(body["questions"]), 5)
        q_types = {q["questionType"] for q in body["questions"]}
        self.assertEqual(q_types, {"MCQ", "CHECKBOXES", "TRUE_FALSE", "SHORT_ANSWER", "PARAGRAPH"})
        stems = [q["questionText"] for q in body["questions"]]
        self.assertEqual(len(stems), len(set(stems)))

    def test_empty_or_unreadable_document_fails_cleanly(self) -> None:
        with self.assertRaises(DocumentExtractionError):
            extract_document_bytes("empty.txt", b"too short")

        res = self.client.post(
            "/v1/questions/generate-sync",
            files=[("files", ("bad.pdf", b"not a valid pdf header", "application/pdf"))],
            data={"subject": "CS", "quantity": "3"},
        )
        self.assertEqual(res.status_code, 422)

    def test_regenerate_single_question_excludes_prior_stems(self) -> None:
        text = (
            "TCP provides reliable byte-stream delivery using sequence numbers and acknowledgments. "
            "UDP is a connectionless transport protocol with minimal header overhead. "
            "DNS translates human-readable domain names into routable IP addresses."
        )
        first = generate_questions_from_text(text, subject="Networks", quantity=1, question_types=["MCQ"])
        stem = first["questions"][0]["questionText"]

        res = self.client.post(
            "/v1/questions/regenerate-one",
            json={
                "sourceText": text,
                "subject": "Networks",
                "difficulty": "MEDIUM",
                "questionType": "MCQ",
                "marks": 2,
                "excludeQuestions": [stem],
            },
        )
        self.assertEqual(res.status_code, 200, res.text)
        self.assertNotEqual(res.json()["question"]["questionText"], stem)

    def test_id_card_blur_and_glare_rejection(self) -> None:
        # Uniform flat grey image -> near-zero Laplacian variance -> blurry RETRY_REQUIRED
        blurry = np.full((240, 360, 3), 128, dtype=np.uint8)
        ok, enc_blur = cv2.imencode(".jpg", blurry)
        self.assertTrue(ok)
        r_blur = analyze_id_card_image(enc_blur.tobytes(), expected_code="UNI2026CS001")
        self.assertEqual(r_blur["recommendedStatus"], "RETRY_REQUIRED")

        # Extreme glare white image -> RETRY_REQUIRED
        glare = np.full((240, 360, 3), 255, dtype=np.uint8)
        cv2.line(glare, (10, 10), (100, 100), (0, 0, 0), 2)
        ok, enc_glare = cv2.imencode(".jpg", glare)
        self.assertTrue(ok)
        r_glare = analyze_id_card_image(enc_glare.tobytes(), expected_code="UNI2026CS001")
        self.assertEqual(r_glare["recommendedStatus"], "RETRY_REQUIRED")

        # Corrupt bytes -> RETRY_REQUIRED
        r_bad = analyze_id_card_image(b"not-an-image", expected_code="UNI2026CS001")
        self.assertEqual(r_bad["recommendedStatus"], "RETRY_REQUIRED")


if __name__ == "__main__":
    unittest.main()

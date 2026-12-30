"""Automated quality, originality, and difficulty validator for Mode B generated questions."""

from __future__ import annotations

import re
from typing import Any, Dict, List, Optional, Sequence, Tuple

BANNED_SOURCE_PATTERNS = [
    r"\baccording\s+to\s+the\s+(?:provided|uploaded|given|above|attached|following)\b",
    r"\b(?:provided|uploaded|given|attached)\s+(?:material|document|notes|ppt|pptx|pdf|slides?|excerpt|passage|text|file|handout)\b",
    r"\bas\s+mentioned\s+in\s+the\b",
    r"\bfrom\s+the\s+(?:provided|uploaded|given|above|slides?|notes|document|excerpt|passage|ppt)\b",
    r"\bbased\s+on\s+the\s+(?:above|provided|uploaded|given|following|slides?|notes|excerpt|passage)\b",
    r"\bdirectly\s+referenced\s+in\b",
    r"\bfollowing\s+(?:excerpt|passage|slide|text\s+excerpt)\b",
    r"\bsource\s+(?:statement|sentence|excerpt|reference|document)\b",
    r"\bderived\s+from\s+source\b",
    r"\bextracted\s+source\s+sentence\b",
    r"\bin\s+the\s+given\s+(?:ppt|pdf|document|notes|material|excerpt)\b",
    r"\bwhich\s+concept\s+best\s+completes\s+the\s+statement\b",
    r"\bselect\s+all\s+key\s+concepts\s+directly\s+referenced\b",
]

_BANNED_SOURCE_RE = re.compile("|".join(BANNED_SOURCE_PATTERNS), re.IGNORECASE)

FILL_BLANK_RE = re.compile(r"_{3,}")

JUNK_OPTION_WORDS = {
    "a", "an", "the", "and", "or", "but", "if", "then", "else", "when", "where",
    "what", "which", "who", "whom", "whose", "why", "how", "into", "onto", "from",
    "with", "without", "within", "about", "above", "below", "between", "among",
    "through", "during", "before", "after", "under", "over", "again", "further",
    "once", "here", "there", "all", "any", "both", "each", "few", "more", "most",
    "other", "some", "such", "only", "own", "same", "than", "too", "very", "just",
    "also", "can", "will", "may", "might", "must", "shall", "should", "would",
    "could", "has", "have", "had", "been", "being", "does", "did", "done", "was",
    "were", "are", "not", "yes", "its", "his", "her", "our", "your", "their",
    "this", "that", "these", "those", "because", "while", "since", "until",
    "used", "uses", "using", "called", "known", "found", "given", "means", "made",
    "make", "makes", "many", "much", "well", "like", "next", "first", "last",
    "two", "three", "four", "five", "one", "zero", "even", "ever", "never",
    "still", "always", "often", "sometimes", "however", "therefore", "thus",
    "hence", "although", "though", "whether", "either", "neither", "note",
    "example", "figure", "table", "page", "slide", "chapter", "section",
}

NONSENSICAL_FALLBACK_OPTIONS = {
    "linear sequential scan",
    "static unindexed cache",
    "unbounded recursive polling",
    "synchronous blocking lock",
    "non-deterministic sampling heuristic",
}

_IRRELEVANT_DISTRACTOR_RE = re.compile(
    r"(?:non-deterministic\s+sampling\s+heuristic|"
    r"secondary\s+disk\s+storage|"
    r"fixed-size\s+static\s+matrix|"
    r"static\s+lookup\s+table\s+independent\s+of|"
    r"unconstrained\s+approximation\s+unrelated\s+to|"
    r"\bunrelated\s+to\b|"
    r"\bindependent\s+of\b\s+[A-Z]|"
    r"\bsortallnodes\b|\bclearbuffer\b|\bhashlookup\b|"
    r"neither\s+.+\s+nor\s+.+\s+applies\s+to\s+problems\s+in|"
    r"forbids\s+applying\s+.+\s+anywhere\s+within|"
    r"uninitialized\s+garbage\s+values|"
    r"skip\s+all\s+measurements\s+and\s+assume|"
    r"\bthe\s+opposite\s+of\b|"
    r"-{2,}\s*SLIDE\s+\d+|"
    r"\b[A-Z]{2,6}\s*\d{3}[A-Z0-9]*[\.\-:])",
    re.IGNORECASE,
)

_SLIDE_CHROME_RE = re.compile(
    r"(?:-{2,}\s*SLIDE\s+\d+|\b[A-Z]{2,6}\s*\d{3}[A-Z0-9]*[\.\-:]\s*[A-Z]|\bthank\s+you\.{2,}|\bquestions\?$)",
    re.IGNORECASE,
)

_MECHANICAL_TEMPLATE_RE = re.compile(
    r"^which\s+concept\s+in\s+.+\s+matches\s+the\s+description\s*:",
    re.IGNORECASE,
)

_HARD_SIGNAL_RE = re.compile(
    r"\b(justify|prove|determine whether|reconstruct|derive|postorder.*given|given.*inorder|"
    r"minimum height change|restore balance|rebalance|peak stack|peak queue|maximum.*minimum|"
    r"worst-case|edge case|impossible|feasible|uniquely|must be|can it be|contradict|"
    r"compare.*complexity|time complexity|space complexity|ambiguity|evaluate|multi-step|"
    r"both.*and.*height|at least|at most|bounds?|range of|exact number|satisfy|violate)\b",
    re.IGNORECASE,
)

_MEDIUM_SIGNAL_RE = re.compile(
    r"\b(calculate|compute|how many|what is the maximum number|what is the minimum|"
    r"what sequence|traversal|parenthetical|balance factor|distinguish|compare|difference between|"
    r"classify|classified|predict|output|result|produced by|suppose|consider|if a |"
    r"given a |which nodes|what would|apply|convert|equivalent|represents|level of|"
    r"siblings?|ancestor|descendant|indegree.*outdegree|outdegree.*indegree)\b",
    re.IGNORECASE,
)


def _norm_tokens(text: str) -> List[str]:
    return re.findall(r"[a-z0-9]+", (text or "").lower())


def _ngram_overlap(candidate: str, source_lines: Sequence[str], n: int = 7) -> float:
    """Return max fraction of candidate n-grams found verbatim in any single source line."""
    c_toks = _norm_tokens(candidate)
    if len(c_toks) < n + 2:
        return 0.0
    c_ngrams = {tuple(c_toks[i : i + n]) for i in range(len(c_toks) - n + 1)}
    if not c_ngrams:
        return 0.0
    best = 0.0
    for line in source_lines:
        l_toks = _norm_tokens(line)
        if len(l_toks) < n:
            continue
        l_ngrams = {tuple(l_toks[i : i + n]) for i in range(len(l_toks) - n + 1)}
        hit = len(c_ngrams & l_ngrams) / len(c_ngrams)
        if hit > best:
            best = hit
    return best


def _is_tautological_equality(text: str) -> bool:
    """Detect nonsensical 'X is equal to X' statements caused by blind word swaps."""
    m = re.search(r"(.{10,}?)\s+(?:is\s+equal\s+to|equals|=)\s+(.{10,})", (text or "").lower().rstrip(" ."))
    if not m:
        return False
    lhs = re.sub(r"[^a-z0-9\s]", "", m.group(1)).strip()
    rhs = re.sub(r"[^a-z0-9\s]", "", m.group(2)).strip()
    if lhs and rhs and (lhs == rhs or lhs.endswith(rhs) or rhs.endswith(lhs)):
        return True
    return False


_BAD_TRAILING_WORDS = {"the", "a", "an", "of", "to", "in", "on", "at", "for", "with", "and", "or", "is", "are", "was", "by"}


def _is_valid_option_text(text: str) -> Tuple[bool, Optional[str]]:
    clean = (text or "").strip()
    if not clean:
        return False, "Option text is empty."
    low = re.sub(r"[^a-z0-9\s]", "", clean.lower()).strip()
    if low in NONSENSICAL_FALLBACK_OPTIONS:
        return False, f"Nonsensical placeholder option rejected: '{clean}'."
    if _IRRELEVANT_DISTRACTOR_RE.search(clean):
        return False, f"Irrelevant filler distractor rejected: '{clean}'."
    if _is_tautological_equality(clean):
        return False, f"Tautological equality option rejected: '{clean}'."
    words = clean.rstrip(" .,:;").split()
    if len(words) >= 5 and words[-1].lower() in _BAD_TRAILING_WORDS:
        return False, f"Option appears truncated mid-phrase: '{clean}'."
    toks = _norm_tokens(clean)
    # Allow pure numbers (e.g. "0", "15", "31", "-1") or short math tokens (e.g. "N", "H", "O(n)")
    is_numeric_or_math = bool(re.fullmatch(r"[\d+\-*/^().,\s=<>!|±∞≤≥]+", clean)) or bool(
        re.fullmatch(r"[A-Za-z0-9_()\s+\-*/^=,\[\]{}]+", clean) and any(ch in clean for ch in "0123456789^+-=*/()")
    )
    if not is_numeric_or_math and len(toks) == 1 and toks[0] in JUNK_OPTION_WORDS:
        return False, f"Stopword/filler option rejected: '{clean}'."
    return True, None


def validate_generated_question(
    q: Dict[str, Any],
    *,
    source_lines: Sequence[str] = (),
    requested_difficulty: str = "MIXED",
    allowed_topics: Sequence[str] = (),
) -> Tuple[bool, List[str]]:
    """Validate a single Mode B question against all 8 quality criteria.

    Returns (passed, list_of_failure_reasons).
    """
    reasons: List[str] = []
    q_text = (q.get("questionText") or "").strip()
    q_type = (q.get("questionType") or "MCQ").upper()
    q_diff = (q.get("difficulty") or "MEDIUM").upper()
    explanation = (q.get("explanation") or "").strip()

    # 1. Basic length & self-containment
    if len(q_text) < 20:
        reasons.append("Question stem is too short to be self-contained.")
    if q_text.count('"') % 2 != 0:
        reasons.append("Unbalanced quotation marks in question stem.")
    if q_text.count("(") != q_text.count(")"):
        reasons.append("Unbalanced parentheses in question stem.")

    # 2. Zero references to uploaded study material / excerpts
    if _BANNED_SOURCE_RE.search(q_text):
        reasons.append("Question refers directly to uploaded/provided study material.")
    if _BANNED_SOURCE_RE.search(explanation):
        reasons.append("Explanation leaks source-excerpt reference phrasing.")
    if FILL_BLANK_RE.search(q_text):
        reasons.append("Slide fill-in-the-blank template detected.")
    if _MECHANICAL_TEMPLATE_RE.search(q_text):
        reasons.append("Repetitive mechanical template wording rejected.")
    if _SLIDE_CHROME_RE.search(q_text):
        reasons.append("Slide metadata/course-code contamination detected in question stem.")

    # 2b. Topic-question consistency: question topic must actually match what the question asks/answers
    q_topic = (q.get("topic") or "").strip()
    if q_topic and q_topic.lower() not in ("general", "core concepts", "engineering", "assessment", "multi-document assessment"):
        topic_toks = [t for t in _norm_tokens(q_topic) if len(t) >= 4 and t not in JUNK_OPTION_WORDS]
        if topic_toks:
            correct_text = " ".join(
                (o.get("optionText") or "") for o in (q.get("options") or []) if o.get("isCorrect")
            )
            focus_hay = f"{q_text} {correct_text} {q.get('expectedAnswer') or ''} {explanation}".lower()
            if not any(t in focus_hay or t.rstrip("s") in focus_hay for t in topic_toks):
                reasons.append(f"Topic '{q_topic}' does not match the concept tested by the question.")

    # 3. Topic relevance (when explicit topics are provided and stem doesn't mention subject/domain terms)
    if allowed_topics:
        haystack = f"{q.get('topic', '')} {q.get('subject', '')} {q_text}".lower()
        topic_hit = any(
            any(tok in haystack for tok in _norm_tokens(t) if len(tok) >= 3)
            for t in allowed_topics
            if t and t.strip()
        )
        if not topic_hit:
            reasons.append("Question does not align with the selected topic(s).")

    # 4. Cognitive difficulty alignment
    if q_diff == "HARD" and not _HARD_SIGNAL_RE.search(q_text) and q_type not in ("PARAGRAPH",):
        reasons.append("Question labeled HARD lacks multi-step reasoning, analysis, or justification cues.")
    if q_diff == "MEDIUM" and not _MEDIUM_SIGNAL_RE.search(q_text) and not _HARD_SIGNAL_RE.search(q_text):
        if re.match(r"^(what is (?:a|an|the)|define )\b", q_text, re.IGNORECASE) and q_type == "MCQ":
            reasons.append("Question labeled MEDIUM is only basic definition recall.")

    # 5 & 6. Option quality & answer-key validity
    options = q.get("options") or []
    # Technical KCL/KVL cross-label sanity check on TRUE/correct statements
    def _has_kcl_kvl_confusion(stmt: str) -> bool:
        s_low = (stmt or "").lower()
        claims_kcl = bool(re.search(r"\b(?:kirchhoff'?s?\s+current\s+law|kcl)\b", s_low)) and not bool(
            re.search(r"\b(?:kirchhoff'?s?\s+voltage\s+law|kvl|differs?\s+from|contrasts?\s+with|rather\s+than|versus|vs\.?|not)\b", s_low)
        )
        claims_kvl = bool(re.search(r"\b(?:kirchhoff'?s?\s+voltage\s+law|kvl)\b", s_low)) and not bool(
            re.search(r"\b(?:kirchhoff'?s?\s+current\s+law|kcl|differs?\s+from|contrasts?\s+with|rather\s+than|versus|vs\.?|not)\b", s_low)
        )
        if claims_kcl and re.search(r"voltage\s+(?:increases|drops)\s+around\s+a\s+closed\s+loop", s_low):
            return True
        if claims_kvl and re.search(r"currents?\s+(?:entering|leaving)\s+a\s+junction", s_low):
            return True
        return False

    def _has_jk_mapping_error(stmt: str) -> bool:
        s_low = (stmt or "").lower()
        if "jk" not in f"{q_text} {q.get('topic', '')}".lower():
            return False
        # Canonical JK flip-flop characteristic table:
        # 00 -> No change / Q(t), 01 -> Reset / 0, 10 -> Set / 1, 11 -> Complement / Q'(t)
        for j_val, k_val in (("0", "0"), ("0", "1"), ("1", "0"), ("1", "1")):
            pat = rf"\bj\s*=\s*{j_val}\s*,\s*k\s*=\s*{k_val}\b\s*(?:gives|produces|->|:|=>)\s*([^;]+)"
            for m in re.finditer(pat, s_low):
                rhs = m.group(1)
                has_reset = ("reset" in rhs) or ("= 0" in rhs)
                has_set = bool(re.search(r"\bset\b", rhs)) or ("= 1" in rhs)
                if (j_val, k_val) == ("0", "0"):
                    if "no change" not in rhs and not ("q(t)" in rhs and "q'(t)" not in rhs):
                        return True
                elif (j_val, k_val) == ("0", "1"):
                    if not (has_reset and not has_set):
                        return True
                elif (j_val, k_val) == ("1", "0"):
                    if not (has_set and not has_reset):
                        return True
                elif (j_val, k_val) == ("1", "1"):
                    if "complement" not in rhs and "q'(t)" not in rhs:
                        return True
        return False

    for opt in options:
        if opt.get("isCorrect") and _has_kcl_kvl_confusion(opt.get("optionText") or ""):
            reasons.append(f"Correct option confuses KCL and KVL definitions: '{opt.get('optionText')}'.")
        if opt.get("isCorrect") and _has_jk_mapping_error(opt.get("optionText") or ""):
            reasons.append(f"Correct option contains an invalid JK flip-flop mapping: '{opt.get('optionText')}'.")
    if q_type == "TRUE_FALSE" and q.get("correctBooleanAnswer") is True:
        if _has_kcl_kvl_confusion(q_text):
            reasons.append("TRUE statement confuses KCL and KVL definitions.")
        if _has_jk_mapping_error(q_text):
            reasons.append("TRUE statement contains an invalid JK flip-flop mapping.")

    if q_type in ("MCQ", "CHECKBOXES"):
        if len(options) != 4:
            reasons.append(f"{q_type} must have exactly 4 options (got {len(options)}).")
        seen_norm = set()
        correct_count = 0
        for opt in options:
            ot = (opt.get("optionText") or "").strip()
            ok, opt_err = _is_valid_option_text(ot)
            if not ok and opt_err:
                reasons.append(opt_err)
            key = re.sub(r"[^a-z0-9+\-*/=<>]", "", ot.lower())
            if key in seen_norm:
                reasons.append(f"Duplicate option detected: '{ot}'.")
            seen_norm.add(key)
            if opt.get("isCorrect"):
                correct_count += 1
        if q_type == "MCQ" and correct_count != 1:
            reasons.append(f"MCQ must have exactly 1 correct option (got {correct_count}).")
        if q_type == "CHECKBOXES" and (correct_count < 2 or correct_count >= 4):
            reasons.append(f"CHECKBOXES must have 2 or 3 correct options (got {correct_count}).")
        if q_type == "CHECKBOXES" and not re.search(
            r"\b(all that apply|select all|which of the following.*(?:are|statements)|more than one|multiple)\b",
            q_text,
            re.IGNORECASE,
        ):
            reasons.append("CHECKBOXES stem should clearly indicate that multiple options may be correct.")
    elif q_type == "TRUE_FALSE":
        bool_ans = q.get("correctBooleanAnswer")
        if not isinstance(bool_ans, bool):
            reasons.append("TRUE_FALSE must specify a boolean correctBooleanAnswer.")
        if len(options) != 2:
            reasons.append("TRUE_FALSE must have exactly 2 options (True/False).")
    elif q_type in ("SHORT_ANSWER", "PARAGRAPH"):
        if not (q.get("expectedAnswer") or "").strip():
            reasons.append(f"{q_type} must include an expectedAnswer.")
        if not (q.get("markingRubric") or "").strip():
            reasons.append(f"{q_type} must include a markingRubric.")

    # 7. Originality (not copied verbatim from a single slide/sentence)
    if source_lines and q_type not in ("PARAGRAPH",):
        overlap = _ngram_overlap(q_text, source_lines, n=7)
        if overlap >= 0.72:
            reasons.append("Question wording copies a source line too closely.")

    # 8. Difficulty label matches requested single difficulty
    req_d = (requested_difficulty or "MIXED").upper()
    if req_d in ("EASY", "MEDIUM", "HARD") and q_diff != req_d:
        reasons.append(f"Generated difficulty '{q_diff}' does not match requested '{req_d}'.")

    return len(reasons) == 0, reasons


def _concept_tokens(q: Dict[str, Any]) -> set[str]:
    """Extract content tokens from stem plus correct option text(s), ignoring bare True/False."""
    parts: List[str] = [str(q.get("questionText") or "")]
    for opt in (q.get("options") or []):
        if opt.get("isCorrect"):
            ot = str(opt.get("optionText") or "").strip()
            if ot.lower() not in {"true", "false"}:
                parts.append(ot)
    exp_ans = str(q.get("expectedAnswer") or "").strip()
    if exp_ans and exp_ans.lower() not in {"true", "false"}:
        parts.append(exp_ans)
    raw = " ".join(parts).lower()
    return {w for w in re.findall(r"[a-z0-9]{3,}", raw) if w not in JUNK_OPTION_WORDS}


def are_questions_concept_duplicates(
    q_a: Dict[str, Any],
    q_b: Dict[str, Any],
    jaccard_threshold: float = 0.58,
) -> bool:
    """Detect exact or cross-type near-duplicates testing the same fact/definition.

    Catches pairs like:
      - MCQ: "What accurately defines multilinked list?" -> "A list with two or more logical key sequences."
      - TF : "multilinked list is accurately characterized as: A list with two or more logical key sequences."
    whose stem-only Jaccard is low (~0.19) even though they test the exact same definition.
    """
    ta = _concept_tokens(q_a)
    tb = _concept_tokens(q_b)
    if not ta or not tb:
        return False
    inter = len(ta & tb)
    union = len(ta | tb)
    if union > 0 and (inter / float(union)) >= jaccard_threshold:
        return True
    topic_a = re.sub(r"[^a-z0-9]+", " ", str(q_a.get("topic") or "").lower()).strip()
    topic_b = re.sub(r"[^a-z0-9]+", " ", str(q_b.get("topic") or "").lower()).strip()
    if topic_a and topic_a == topic_b:
        smaller = min(len(ta), len(tb))
        if smaller >= 5 and (inter / float(smaller)) >= 0.80:
            return True
    return False

import React, { useMemo } from 'react';
import katex from 'katex';
import 'katex/dist/katex.min.css';

/**
 * Splits text containing LaTeX math delimiters ($$...$$, \[...\], \(...\), $...$)
 * into ordered plain-text and math tokens.
 */
function tokenizeMath(input) {
  const src = String(input ?? '');
  if (!src) return [];

  const tokens = [];
  // Match display math first ($$...$$ or \[...\]), then inline math (\(...\) or $...$)
  // Avoid matching bare currency like "$100" followed by prose by requiring closing "$" without leading/trailing unescaped space on short spans.
  const regex = /\$\$([\s\S]+?)\$\$|\\\[([\s\S]+?)\\\]|\\\(([\s\S]+?)\\\)|\$(?!\s)([^$\n]+?)(?<!\s)\$/g;

  let lastIndex = 0;
  let match;
  while ((match = regex.exec(src)) !== null) {
    if (match.index > lastIndex) {
      tokens.push({ kind: 'text', value: src.slice(lastIndex, match.index) });
    }
    if (match[1] !== undefined) {
      tokens.push({ kind: 'display', value: match[1].trim() });
    } else if (match[2] !== undefined) {
      tokens.push({ kind: 'display', value: match[2].trim() });
    } else if (match[3] !== undefined) {
      tokens.push({ kind: 'inline', value: match[3].trim() });
    } else if (match[4] !== undefined) {
      const inner = match[4].trim();
      // Guard against accidental single-dollar currency pairs like "$5 and $10"
      const looksLikeCurrency = /^\d+(\.\d+)?\s+(and|or|to|per|for|is)\s+/i.test(inner);
      if (looksLikeCurrency) {
        tokens.push({ kind: 'text', value: match[0] });
      } else {
        tokens.push({ kind: 'inline', value: inner });
      }
    }
    lastIndex = regex.lastIndex;
  }

  if (lastIndex < src.length) {
    tokens.push({ kind: 'text', value: src.slice(lastIndex) });
  }
  return tokens;
}

function renderLatexSafely(latex, displayMode) {
  try {
    return katex.renderToString(latex, {
      displayMode,
      throwOnError: false,
      strict: 'ignore',
      trust: false,
      output: 'html'
    });
  } catch {
    return null;
  }
}

/**
 * Renders text mixed with LaTeX mathematical expressions using KaTeX.
 * Safe against XSS: plain text segments are rendered as React text nodes,
 * and dangerouslySetInnerHTML is only passed sanitized KaTeX HTML output.
 */
export default function MathText({ text, className = '', inline = false }) {
  const tokens = useMemo(() => tokenizeMath(text), [text]);

  if (tokens.length === 0) return null;

  const Wrapper = inline ? 'span' : 'div';
  return (
    <Wrapper className={`math-text ${inline ? '' : 'whitespace-pre-wrap'} ${className}`}>
      {tokens.map((tok, idx) => {
        if (tok.kind === 'text') {
          return <React.Fragment key={idx}>{tok.value}</React.Fragment>;
        }
        const displayMode = tok.kind === 'display';
        const html = renderLatexSafely(tok.value, displayMode);
        if (!html) {
          return (
            <span key={idx} className="font-mono text-xs px-1 rounded bg-surface-alt">
              {tok.value}
            </span>
          );
        }
        if (displayMode && !inline) {
          return (
            <span
              key={idx}
              className="block my-2 overflow-x-auto py-1"
              dangerouslySetInnerHTML={{ __html: html }}
            />
          );
        }
        return (
          <span
            key={idx}
            className="inline-block align-middle mx-0.5"
            dangerouslySetInnerHTML={{ __html: html }}
          />
        );
      })}
    </Wrapper>
  );
}

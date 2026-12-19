import React from 'react';
import { Linking, StyleSheet, Text, View } from 'react-native';

import { useTheme } from '../theme';

interface MarkdownMathProps {
  content: string;
}

const LATEX_SYMBOLS: Array<[RegExp, string]> = [
  [/\\alpha\b/g, 'α'],
  [/\\beta\b/g, 'β'],
  [/\\gamma\b/g, 'γ'],
  [/\\delta\b/g, 'δ'],
  [/\\Delta\b/g, 'Δ'],
  [/\\epsilon\b/g, 'ε'],
  [/\\theta\b/g, 'θ'],
  [/\\lambda\b/g, 'λ'],
  [/\\mu\b/g, 'μ'],
  [/\\pi\b/g, 'π'],
  [/\\sigma\b/g, 'σ'],
  [/\\Sigma\b/g, 'Σ'],
  [/\\omega\b/g, 'ω'],
  [/\\Omega\b/g, 'Ω'],
  [/\\infty\b/g, '∞'],
  [/\\sum\b/g, '∑'],
  [/\\prod\b/g, '∏'],
  [/\\int\b/g, '∫'],
  [/\\sqrt\{([^}]+)\}/g, '√($1)'],
  [/\\frac\{([^}]+)\}\{([^}]+)\}/g, '($1 / $2)'],
  [/\\leq\b|\\le\b/g, '≤'],
  [/\\geq\b|\\ge\b/g, '≥'],
  [/\\neq\b|\\ne\b/g, '≠'],
  [/\\approx\b/g, '≈'],
  [/\\equiv\b/g, '≡'],
  [/\\times\b/g, '×'],
  [/\\cdot\b/g, '·'],
  [/\\pm\b/g, '±'],
  [/\\to\b|\\rightarrow\b/g, '→'],
  [/\\leftarrow\b/g, '←'],
  [/\\Rightarrow\b/g, '⇒'],
  [/\\in\b/g, '∈'],
  [/\\notin\b/g, '∉'],
  [/\\subset\b/g, '⊂'],
  [/\\subseteq\b/g, '⊆'],
  [/\\cup\b/g, '∪'],
  [/\\cap\b/g, '∩'],
  [/\\forall\b/g, '∀'],
  [/\\exists\b/g, '∃'],
  [/\\partial\b/g, '∂'],
  [/\^2\b/g, '²'],
  [/\^3\b/g, '³'],
  [/\^n\b/g, 'ⁿ'],
];

function prettifyLatex(raw: string): string {
  let out = raw.trim();
  for (const [pattern, replacement] of LATEX_SYMBOLS) {
    out = out.replace(pattern, replacement);
  }
  return out;
}

function openExternalUrl(url: string) {
  void Linking.openURL(url).catch(() => {});
}

const INLINE_PATTERN =
  /(`[^`]+`|\$\$[^$\n]+\$\$|\$(?!\s)[^$\n]+?(?<!\s)\$|\[[^\]]+\]\(https?:\/\/[^\s)]+\)|\*\*[^*]+\*\*|\*[^*]+\*|https?:\/\/[^\s<>"')]+)/g;

/**
 * Pure React Native offline Markdown + prettified LaTeX math renderer.
 * Zero WebView overhead and works identically on Android, iOS, and web.
 */
export function MarkdownMath({ content }: MarkdownMathProps) {
  const { tokens } = useTheme();

  const renderInline = (text: string, keyPrefix: string): React.ReactNode[] => {
    const nodes: React.ReactNode[] = [];
    INLINE_PATTERN.lastIndex = 0;
    let lastIndex = 0;
    let match: RegExpExecArray | null;
    let seq = 0;

    while ((match = INLINE_PATTERN.exec(text)) !== null) {
      if (match.index > lastIndex) {
        nodes.push(text.slice(lastIndex, match.index));
      }
      const token = match[0];
      const k = `${keyPrefix}-${seq++}`;

      if (token.startsWith('`') && token.endsWith('`')) {
        nodes.push(
          <Text
            key={k}
            style={[
              styles.inlineCode,
              {
                color: tokens.textPrimary,
                backgroundColor: tokens.surfaceHover,
              },
            ]}>
            {token.slice(1, -1)}
          </Text>,
        );
      } else if (token.startsWith('$$') && token.endsWith('$$')) {
        nodes.push(
          <Text
            key={k}
            style={[
              styles.inlineMath,
              { color: tokens.accent, backgroundColor: tokens.accentSoft },
            ]}>
            {prettifyLatex(token.slice(2, -2))}
          </Text>,
        );
      } else if (token.startsWith('$') && token.endsWith('$')) {
        nodes.push(
          <Text
            key={k}
            style={[
              styles.inlineMath,
              { color: tokens.accent, backgroundColor: tokens.accentSoft },
            ]}>
            {prettifyLatex(token.slice(1, -1))}
          </Text>,
        );
      } else if (token.startsWith('[')) {
        const linkMatch = /^\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)$/.exec(token);
        if (linkMatch) {
          const [, label, href] = linkMatch;
          nodes.push(
            <Text
              key={k}
              onPress={() => openExternalUrl(href)}
              style={[styles.link, { color: tokens.accent }]}>
              {label}
            </Text>,
          );
        } else {
          nodes.push(token);
        }
      } else if (token.startsWith('**') && token.endsWith('**')) {
        nodes.push(
          <Text key={k} style={styles.bold}>
            {renderInline(token.slice(2, -2), k)}
          </Text>,
        );
      } else if (token.startsWith('*') && token.endsWith('*')) {
        nodes.push(
          <Text key={k} style={styles.italic}>
            {renderInline(token.slice(1, -1), k)}
          </Text>,
        );
      } else if (/^https?:\/\//.test(token)) {
        nodes.push(
          <Text
            key={k}
            onPress={() => openExternalUrl(token)}
            style={[styles.link, { color: tokens.accent }]}>
            {token}
          </Text>,
        );
      } else {
        nodes.push(token);
      }
      lastIndex = INLINE_PATTERN.lastIndex;
    }

    if (lastIndex < text.length) {
      nodes.push(text.slice(lastIndex));
    }
    return nodes;
  };

  const lines = content.replace(/\r\n/g, '\n').split('\n');
  const blocks: React.ReactNode[] = [];
  let i = 0;
  let blockKey = 0;

  while (i < lines.length) {
    const trimmed = lines[i].trim();
    if (!trimmed) {
      i += 1;
      continue;
    }

    // Fenced code block ```
    if (trimmed.startsWith('```')) {
      const codeLines: string[] = [];
      i += 1;
      while (i < lines.length && !lines[i].trim().startsWith('```')) {
        codeLines.push(lines[i]);
        i += 1;
      }
      if (i < lines.length) i += 1;
      blocks.push(
        <View
          key={`b-${blockKey++}`}
          style={[
            styles.codeBlock,
            {
              backgroundColor: tokens.canvasBg,
              borderColor: tokens.borderSubtle,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          <Text style={[styles.codeText, { color: tokens.textPrimary }]}>
            {codeLines.join('\n')}
          </Text>
        </View>,
      );
      continue;
    }

    // Display math block $$ ... $$
    if (trimmed.startsWith('$$')) {
      let mathText = '';
      if (trimmed.length > 4 && trimmed.endsWith('$$')) {
        mathText = trimmed.slice(2, -2);
        i += 1;
      } else {
        const mathLines = [trimmed.slice(2)];
        i += 1;
        while (i < lines.length && !lines[i].trim().endsWith('$$')) {
          mathLines.push(lines[i]);
          i += 1;
        }
        if (i < lines.length) {
          mathLines.push(lines[i].trim().slice(0, -2));
          i += 1;
        }
        mathText = mathLines.join('\n');
      }
      blocks.push(
        <View
          key={`b-${blockKey++}`}
          style={[
            styles.mathBlock,
            {
              backgroundColor: tokens.canvasBg,
              borderColor: tokens.border,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          <Text style={[styles.mathBlockText, { color: tokens.accent }]}>
            {prettifyLatex(mathText)}
          </Text>
        </View>,
      );
      continue;
    }

    // Headings # .. ####
    const headingMatch = /^(#{1,4})\s+(.+)$/.exec(trimmed);
    if (headingMatch) {
      const level = headingMatch[1].length;
      blocks.push(
        <Text
          key={`b-${blockKey++}`}
          style={[
            level === 1
              ? styles.h1
              : level === 2
                ? styles.h2
                : styles.h3,
            { color: tokens.textPrimary },
          ]}>
          {renderInline(headingMatch[2], `h-${blockKey}`)}
        </Text>,
      );
      i += 1;
      continue;
    }

    // Blockquote
    if (trimmed.startsWith('>')) {
      const quoteLines: string[] = [];
      while (i < lines.length && lines[i].trim().startsWith('>')) {
        quoteLines.push(lines[i].trim().replace(/^>\s?/, ''));
        i += 1;
      }
      blocks.push(
        <View
          key={`b-${blockKey++}`}
          style={[
            styles.quote,
            { borderLeftColor: tokens.accent, backgroundColor: tokens.surfaceHover },
          ]}>
          {quoteLines.map((ql, idx) => (
            <Text key={idx} style={[styles.body, { color: tokens.textSecondary }]}>
              {renderInline(ql, `q-${blockKey}-${idx}`)}
            </Text>
          ))}
        </View>,
      );
      continue;
    }

    // Unordered list
    if (/^[-*]\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^[-*]\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^[-*]\s+/, ''));
        i += 1;
      }
      blocks.push(
        <View key={`b-${blockKey++}`} style={styles.list}>
          {items.map((item, idx) => (
            <View key={idx} style={styles.listItem}>
              <Text style={[styles.bullet, { color: tokens.textMuted }]}>•</Text>
              <Text style={[styles.listText, { color: tokens.textSecondary }]}>
                {renderInline(item, `ul-${blockKey}-${idx}`)}
              </Text>
            </View>
          ))}
        </View>,
      );
      continue;
    }

    // Ordered list
    if (/^\d+\.\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^\d+\.\s+/, ''));
        i += 1;
      }
      blocks.push(
        <View key={`b-${blockKey++}`} style={styles.list}>
          {items.map((item, idx) => (
            <View key={idx} style={styles.listItem}>
              <Text style={[styles.bullet, { color: tokens.textMuted }]}>{idx + 1}.</Text>
              <Text style={[styles.listText, { color: tokens.textSecondary }]}>
                {renderInline(item, `ol-${blockKey}-${idx}`)}
              </Text>
            </View>
          ))}
        </View>,
      );
      continue;
    }

    // Paragraph
    const paraLines: string[] = [];
    while (
      i < lines.length &&
      lines[i].trim() !== '' &&
      !lines[i].trim().startsWith('```') &&
      !lines[i].trim().startsWith('$$') &&
      !/^#{1,4}\s+/.test(lines[i].trim()) &&
      !lines[i].trim().startsWith('>') &&
      !/^[-*]\s+/.test(lines[i].trim()) &&
      !/^\d+\.\s+/.test(lines[i].trim())
    ) {
      paraLines.push(lines[i].trim());
      i += 1;
    }
    blocks.push(
      <Text key={`b-${blockKey++}`} style={[styles.body, { color: tokens.textSecondary }]}>
        {renderInline(paraLines.join(' '), `p-${blockKey}`)}
      </Text>,
    );
  }

  return <View style={styles.root}>{blocks}</View>;
}

const styles = StyleSheet.create({
  root: {
    gap: 8,
  },
  h1: {
    fontSize: 18,
    fontWeight: '700',
    marginTop: 6,
  },
  h2: {
    fontSize: 15,
    fontWeight: '600',
    marginTop: 4,
  },
  h3: {
    fontSize: 14,
    fontWeight: '600',
    marginTop: 2,
  },
  body: {
    fontSize: 14,
    lineHeight: 20,
  },
  bold: {
    fontWeight: '700',
  },
  italic: {
    fontStyle: 'italic',
  },
  inlineCode: {
    fontFamily: 'monospace',
    fontSize: 12,
  },
  inlineMath: {
    fontFamily: 'monospace',
    fontSize: 13,
  },
  link: {
    textDecorationLine: 'underline',
  },
  codeBlock: {
    borderWidth: 1,
    padding: 10,
  },
  codeText: {
    fontFamily: 'monospace',
    fontSize: 12,
    lineHeight: 18,
  },
  mathBlock: {
    borderWidth: 1,
    padding: 12,
    alignItems: 'center',
  },
  mathBlockText: {
    fontFamily: 'monospace',
    fontSize: 14,
    lineHeight: 20,
    textAlign: 'center',
  },
  quote: {
    borderLeftWidth: 3,
    paddingHorizontal: 10,
    paddingVertical: 6,
    gap: 2,
  },
  list: {
    gap: 4,
  },
  listItem: {
    flexDirection: 'row',
    gap: 8,
    paddingLeft: 4,
  },
  bullet: {
    fontSize: 14,
    lineHeight: 20,
    minWidth: 14,
  },
  listText: {
    flex: 1,
    fontSize: 14,
    lineHeight: 20,
  },
});

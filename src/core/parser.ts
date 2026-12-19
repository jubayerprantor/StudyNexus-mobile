/**
 * Markdown roadmap table parser ported from `StudyNexus-main/crates/core/src/parser.rs`.
 */

export const MISSING_HEADER_MESSAGE = 'Could not find a valid Markdown table header.';

export class ParseError extends Error {
  constructor(message: string = MISSING_HEADER_MESSAGE) {
    super(message);
    this.name = 'ParseError';
  }
}

export interface ParsedTopic {
  title: string;
  done: boolean;
}

export interface ParsedMilestone {
  dayNumber: number;
  title: string;
  objective: string;
  topics: ParsedTopic[];
  durationDays: number;
}

/** Legacy-compatible raw output matching `legacy/src/lib/parser.ts` (keeps `[x]` / `[ ]` prefixes). */
export interface RawParsedMilestone {
  dayNumber: number;
  title: string;
  objective: string;
  topics: string[];
  durationDays: number;
}

/** Converts a legacy topic string (possibly prefixed with `[x]` or `[ ]`) into a structured topic. */
export function parseTopicFromRaw(raw: string): ParsedTopic {
  const trimmed = raw.trim();
  if (trimmed.startsWith('[x]')) {
    return {
      title: trimmed.slice(3).trim(),
      done: true,
    };
  }
  if (trimmed.startsWith('[ ]')) {
    return {
      title: trimmed.slice(3).trim(),
      done: false,
    };
  }
  return {
    title: trimmed,
    done: false,
  };
}

/** Parses a markdown roadmap table into structured milestones and topics. */
export function parseMarkdownTable(markdown: string): ParsedMilestone[] {
  const rawRows = parseMarkdownTableRaw(markdown);
  return rawRows.map((row) => ({
    dayNumber: row.dayNumber,
    title: row.title,
    objective: row.objective,
    topics: row.topics.map(parseTopicFromRaw),
    durationDays: row.durationDays,
  }));
}

/** Parses a markdown roadmap table returning raw topic strings exactly as legacy does. */
export function parseMarkdownTableRaw(markdown: string): RawParsedMilestone[] {
  const lines = markdown.trim().split('\n');

  const headerIndex = lines.findIndex((line) => {
    const lower = line.toLowerCase();
    return line.includes('|') && (lower.includes('day') || lower.includes('milestone'));
  });

  if (headerIndex === -1) {
    throw new ParseError(MISSING_HEADER_MESSAGE);
  }

  const headers = splitTableCells(lines[headerIndex]);

  const taskColIdx = headers.findIndex((h) => {
    const lower = h.toLowerCase();
    return lower.includes('topics') || lower.includes('tasks');
  });

  const durationColIdx = headers.findIndex((h) => {
    const lower = h.toLowerCase();
    return lower.includes('duration') || lower.includes('allocated days');
  });

  const roadmap: RawParsedMilestone[] = [];
  for (let i = headerIndex + 2; i < lines.length; i += 1) {
    const row = lines[i];
    if (!row.includes('|')) {
      continue;
    }
    const cells = splitTableCells(row);
    if (cells.length < 2) {
      continue;
    }

    const parsedDay = jsParseInt(cells[0]);
    const dayNumber = parsedDay !== null && parsedDay > 0 ? parsedDay : roadmap.length + 1;

    const cleanedTitle = stripHtmlTags(cells[1]);
    const title = cleanedTitle.length === 0 ? 'Untitled Milestone' : cleanedTitle;

    const objective = cells[2] !== undefined ? stripHtmlTags(cells[2]) : '';

    const topics =
      taskColIdx !== -1 ? extractTopicStrings(cells[taskColIdx] ?? '') : [];

    let durationDays = 7;
    if (durationColIdx !== -1 && cells[durationColIdx] !== undefined) {
      const parsedDuration = jsParseInt(cells[durationColIdx]);
      if (parsedDuration !== null && parsedDuration > 0) {
        durationDays = parsedDuration;
      }
    }

    roadmap.push({
      dayNumber,
      title,
      objective,
      topics,
      durationDays,
    });
  }

  return roadmap;
}

function splitTableCells(line: string): string[] {
  return line
    .split('|')
    .map((cell) => cell.trim())
    .filter((cell) => cell.length > 0);
}

/** Strips HTML tags using the same `<[^>]*>?` scan as `parser.rs` (preserving entities like `&amp;`). */
function stripHtmlTags(input: string): string {
  let out = '';
  let i = 0;
  while (i < input.length) {
    if (input[i] === '<') {
      i += 1;
      while (i < input.length && input[i] !== '>') {
        i += 1;
      }
      if (i < input.length && input[i] === '>') {
        i += 1;
      }
    } else {
      out += input[i];
      i += 1;
    }
  }
  return out;
}

/** Mimics JavaScript `parseInt` on base-10 leading integers. */
function jsParseInt(input: string): number | null {
  const match = input.trimStart().match(/^[+-]?\d+/);
  if (!match) {
    return null;
  }
  const value = Number.parseInt(match[0], 10);
  return Number.isSafeInteger(value) ? value : null;
}

function extractTopicStrings(taskCell: string): string[] {
  const clean = stripHtmlTags(taskCell).replaceAll('\\n', '\n');
  const checkboxMatches = extractCheckboxMatches(clean);
  if (checkboxMatches.length > 0) {
    return checkboxMatches;
  }

  return splitTopicDelimiters(clean)
    .map((s) => s.trim().replace(/[;\s]+$/, '').trim())
    .filter((s) => Array.from(s).length > 2);
}

function extractCheckboxMatches(input: string): string[] {
  const matches: string[] = [];
  let i = 0;

  while (i + 3 < input.length) {
    const isCheckbox =
      input[i] === '[' &&
      (input[i + 1] === ' ' || input[i + 1] === 'x') &&
      input[i + 2] === ']';

    if (isCheckbox) {
      let end = i + 3;
      while (end < input.length && input[end] !== '[' && input[end] !== '\n') {
        end += 1;
      }
      if (end > i + 3) {
        const match = input.slice(i, end).trim().replace(/[;\s]+$/, '').trim();
        if (match.length > 3) {
          matches.push(match);
        }
      }
      i = end;
    } else {
      i += 1;
    }
  }

  return matches;
}

function splitTopicDelimiters(input: string): string[] {
  const parts: string[] = [];
  let start = 0;
  let i = 0;

  while (i < input.length) {
    const ch = input[i];
    if (ch === '\n' || ch === ',' || ch === '•' || ch === ';') {
      parts.push(input.slice(start, i));
      i += 1;
      start = i;
      continue;
    }

    if (ch >= '0' && ch <= '9') {
      let digitsEnd = i;
      while (digitsEnd < input.length && input[digitsEnd] >= '0' && input[digitsEnd] <= '9') {
        digitsEnd += 1;
      }
      if (digitsEnd < input.length && input[digitsEnd] === '.') {
        parts.push(input.slice(start, i));
        i = digitsEnd + 1;
        start = i;
        continue;
      }
    }

    i += 1;
  }

  parts.push(input.slice(start));
  return parts;
}

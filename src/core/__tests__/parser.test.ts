import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import {
  ParseError,
  parseMarkdownTable,
  parseMarkdownTableRaw,
  type RawParsedMilestone,
} from '../parser';

interface ParserFixture {
  validCases: Array<{
    name: string;
    markdown: string;
    expected: {
      roadmap: RawParsedMilestone[];
    };
  }>;
  errorCases: Array<{
    name: string;
    markdown: string;
    expectedError: string;
  }>;
}

const fixturePath = resolve(
  process.cwd(),
  'StudyNexus-main',
  'crates',
  'core',
  'tests',
  'fixtures',
  'parser.json',
);
const fixture: ParserFixture = JSON.parse(readFileSync(fixturePath, 'utf8'));

describe('parser golden fixtures', () => {
  it.each(fixture.validCases)('valid: $name', (tc) => {
    expect(parseMarkdownTableRaw(tc.markdown)).toEqual(tc.expected.roadmap);
  });

  it.each(fixture.errorCases)('error: $name', (tc) => {
    expect(() => parseMarkdownTableRaw(tc.markdown)).toThrow(ParseError);
    expect(() => parseMarkdownTableRaw(tc.markdown)).toThrow(tc.expectedError);
  });

  it('converts checkbox prefixes into structured topics in parseMarkdownTable', () => {
    const md = fixture.validCases[0].markdown;
    const parsed = parseMarkdownTable(md);
    expect(parsed[0].topics).toEqual([
      { title: 'Stack vs Heap', done: true },
      { title: 'Move semantics', done: false },
      { title: 'Borrowing rules', done: true },
    ]);
  });
});

import { describe, expect, it } from 'vitest';

import type { SessionRecord } from '../../db/repos/session_repo';
import { sessionsToCsv, sessionsToMarkdown } from '../logsExport';

const sampleSessions: SessionRecord[] = [
  {
    id: 's1',
    roadmapId: 'rm1',
    subjectId: null,
    topicId: null,
    title: 'Ownership, "Moves" & Borrows',
    mode: 'focus',
    durationMinutes: 45,
    interruptions: 1,
    notes: 'Good focus\nreviewed ch4',
    localDate: '2026-12-18',
    createdAt: '2026-12-18T14:00:00Z',
    updatedAt: '2026-12-18T14:00:00Z',
  },
  {
    id: 's2',
    roadmapId: null,
    subjectId: null,
    topicId: null,
    title: 'Reading',
    mode: 'continuous',
    durationMinutes: 20,
    interruptions: 0,
    notes: null,
    localDate: '2026-12-17',
    createdAt: '2026-12-17T12:00:00Z',
    updatedAt: '2026-12-17T12:00:00Z',
  },
];

const rmMap = new Map([['rm1', 'Rust Systems']]);

describe('logsExport', () => {
  it('escapes RFC-4180 CSV cells with commas, quotes, and newlines', () => {
    const csv = sessionsToCsv(sampleSessions, rmMap);
    expect(csv).toContain('date,title,mode,duration_minutes,roadmap,interruptions,notes');
    expect(csv).toContain('"Ownership, ""Moves"" & Borrows"');
    expect(csv).toContain('"Good focus\nreviewed ch4"');
    expect(csv).toContain('2026-12-17,Reading,continuous,20,Personal,0,');
  });

  it('formats sessions as a clean Markdown table', () => {
    const md = sessionsToMarkdown(sampleSessions, rmMap);
    expect(md).toContain('# StudyNexus Session Logs');
    expect(md).toContain('| 2026-12-18 | Ownership, "Moves" & Borrows | focus | 45 | Rust Systems | Good focus reviewed ch4 |');
    expect(md).toContain('| 2026-12-17 | Reading | continuous | 20 | Personal |  |');
  });
});

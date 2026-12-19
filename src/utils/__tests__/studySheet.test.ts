import { describe, expect, it } from 'vitest';

import type { RoadmapDetail } from '../../db/repos/roadmap_repo';
import { compileStudySheetMarkdown, studySheetFilename } from '../studySheet';

describe('studySheet', () => {
  it('compiles scratchpad, roadmap resources, and topic notes/resources in order', () => {
    const detail: RoadmapDetail = {
      roadmap: {
        id: 'rm-1',
        subjectId: null,
        name: 'Rust Systems',
        description: 'Deep dive into ownership.',
        color: '#3D6FB3',
        icon: null,
        status: 'active',
        targetDays: 30,
        defaultTimerStyle: 'focus',
        scratchpad: 'Remember to practice borrow checker exercises.',
        isPinned: false,
        archivedAt: null,
        createdAt: '2026-01-01T00:00:00Z',
        updatedAt: '2026-01-01T00:00:00Z',
        totalMilestones: 1,
        completedMilestones: 0,
        totalTopics: 2,
        completedTopics: 1,
        totalMinutes: 45,
      },
      milestones: [
        {
          id: 'ms-1',
          roadmapId: 'rm-1',
          dayNumber: 1,
          title: 'Ownership',
          objective: null,
          status: 'partial',
          completedAt: null,
          durationDays: 5,
          loggedMinutes: 45,
          createdAt: '2026-01-01T00:00:00Z',
          updatedAt: '2026-01-01T00:00:00Z',
          topics: [
            {
              id: 't-1',
              milestoneId: 'ms-1',
              title: 'Moves',
              done: true,
              position: 0,
              completedAt: '2026-01-01T00:00:00Z',
              notesMarkdown: 'Values have a single owner.',
              resources: [{ title: 'The Book', url: 'https://doc.rust-lang.org/book/' }],
              loggedMinutes: 45,
              createdAt: '2026-01-01T00:00:00Z',
              updatedAt: '2026-01-01T00:00:00Z',
            },
            {
              id: 't-2',
              milestoneId: 'ms-1',
              title: 'Empty topic',
              done: false,
              position: 1,
              completedAt: null,
              notesMarkdown: null,
              resources: [],
              loggedMinutes: 0,
              createdAt: '2026-01-01T00:00:00Z',
              updatedAt: '2026-01-01T00:00:00Z',
            },
          ],
        },
      ],
      resources: [
        {
          id: 'res-1',
          roadmapId: 'rm-1',
          title: 'Rustlings',
          url: 'https://github.com/rust-lang/rustlings',
          resourceType: 'course',
          createdAt: '2026-01-01T00:00:00Z',
          updatedAt: '2026-01-01T00:00:00Z',
        },
      ],
    };

    const md = compileStudySheetMarkdown(detail);
    expect(md).toContain('# Rust Systems — Study Sheet');
    expect(md).toContain('## Scratchpad');
    expect(md).toContain('## Roadmap Resources');
    expect(md).toContain('[Rustlings](https://github.com/rust-lang/rustlings) (course)');
    expect(md).toContain('## Day 1: Ownership');
    expect(md).toContain('### [x] Moves');
    expect(md).toContain('Values have a single owner.');
    expect(md).toContain('[The Book](https://doc.rust-lang.org/book/)');
    expect(md).not.toContain('Empty topic');
  });

  it('generates clean kebab-case markdown filenames', () => {
    expect(studySheetFilename('Rust Systems 101!')).toBe('rust-systems-101-study-sheet.md');
  });
});

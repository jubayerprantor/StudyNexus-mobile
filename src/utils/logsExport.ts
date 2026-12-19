/**
 * Pure CSV & Markdown exporters for StudyNexus session logs.
 */

import type { SessionRecord } from '../db/repos/session_repo';

function csvCell(value: string): string {
  if (/[",\r\n]/.test(value)) {
    return `"${value.replace(/"/g, '""')}"`;
  }
  return value;
}

export function sessionsToCsv(
  sessions: readonly SessionRecord[],
  roadmapNamesById: ReadonlyMap<string, string>,
): string {
  const header = 'date,title,mode,duration_minutes,roadmap,interruptions,notes';
  const rows = sessions.map((s) => {
    const roadmapName = s.roadmapId ? (roadmapNamesById.get(s.roadmapId) ?? '') : 'Personal';
    return [
      csvCell(s.localDate),
      csvCell(s.title),
      csvCell(s.mode),
      String(s.durationMinutes),
      csvCell(roadmapName),
      String(s.interruptions),
      csvCell(s.notes ?? ''),
    ].join(',');
  });
  return [header, ...rows].join('\n') + '\n';
}

export function sessionsToMarkdown(
  sessions: readonly SessionRecord[],
  roadmapNamesById: ReadonlyMap<string, string>,
): string {
  const lines: string[] = [
    '# StudyNexus Session Logs',
    '',
    '| Date | Title | Mode | Minutes | Roadmap | Notes |',
    '| --- | --- | --- | --- | --- | --- |',
  ];
  for (const s of sessions) {
    const roadmapName = s.roadmapId ? (roadmapNamesById.get(s.roadmapId) ?? '') : 'Personal';
    const notes = (s.notes ?? '').replace(/\r?\n/g, ' ').replace(/\|/g, '\\|');
    const title = s.title.replace(/\|/g, '\\|');
    lines.push(`| ${s.localDate} | ${title} | ${s.mode} | ${s.durationMinutes} | ${roadmapName} | ${notes} |`);
  }
  return lines.join('\n') + '\n';
}

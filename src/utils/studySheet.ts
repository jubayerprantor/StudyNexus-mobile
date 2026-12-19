/**
 * Pure Markdown Study Sheet compiler for a roadmap's scratchpad, resources,
 * and all topic notes/resources in milestone order.
 */

import type { RoadmapDetail } from '../db/repos/roadmap_repo';

export function compileStudySheetMarkdown(detail: RoadmapDetail): string {
  const lines: string[] = [];
  lines.push(`# ${detail.roadmap.name} — Study Sheet`);
  lines.push('');

  if (detail.roadmap.description?.trim()) {
    lines.push(detail.roadmap.description.trim());
    lines.push('');
  }

  if (detail.roadmap.scratchpad?.trim()) {
    lines.push('## Scratchpad');
    lines.push('');
    lines.push(detail.roadmap.scratchpad.trim());
    lines.push('');
  }

  if (detail.resources.length > 0) {
    lines.push('## Roadmap Resources');
    lines.push('');
    for (const res of detail.resources) {
      lines.push(`- [${res.title}](${res.url}) (${res.resourceType})`);
    }
    lines.push('');
  }

  for (const ms of detail.milestones) {
    const topicsWithContent = ms.topics.filter(
      (t) => (t.notesMarkdown && t.notesMarkdown.trim()) || t.resources.length > 0,
    );
    if (topicsWithContent.length === 0) continue;

    lines.push(`## Day ${ms.dayNumber}: ${ms.title}`);
    lines.push('');

    for (const topic of topicsWithContent) {
      lines.push(`### ${topic.done ? '[x]' : '[ ]'} ${topic.title}`);
      lines.push('');
      if (topic.notesMarkdown?.trim()) {
        lines.push(topic.notesMarkdown.trim());
        lines.push('');
      }
      if (topic.resources.length > 0) {
        lines.push('**Resources:**');
        for (const r of topic.resources) {
          lines.push(`- [${r.title}](${r.url})`);
        }
        lines.push('');
      }
    }
  }

  return lines.join('\n').trim() + '\n';
}

export function studySheetFilename(roadmapName: string): string {
  const slug = roadmapName
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 48);
  return `${slug || 'roadmap'}-study-sheet.md`;
}

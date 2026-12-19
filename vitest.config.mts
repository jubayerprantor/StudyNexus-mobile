import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    environment: 'node',
    include: [
      'src/core/**/*.test.ts',
      'src/db/**/*.test.ts',
      'src/utils/**/*.test.ts',
      'src/theme/**/*.test.ts',
    ],
    globals: false,
  },
});

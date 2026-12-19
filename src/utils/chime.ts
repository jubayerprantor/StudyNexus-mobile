/**
 * Plays the bundled offline D5 -> A5 completion chime via `expo-audio`.
 * Fails silently if audio playback is unavailable or blocked.
 */

import { createAudioPlayer } from 'expo-audio';

const CHIME_ASSET = require('../../assets/sounds/chime.wav');

export function playCompletionChime(): void {
  try {
    const player = createAudioPlayer(CHIME_ASSET);
    player.play();
    setTimeout(() => {
      try {
        player.remove();
      } catch {
        // Ignore cleanup errors.
      }
    }, 1500);
  } catch {
    // Ignore audio errors in restricted/muted environments.
  }
}

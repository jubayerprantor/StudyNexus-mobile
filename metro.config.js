const { getDefaultConfig } = require('expo/metro-config');

const config = getDefaultConfig(__dirname);

const referenceBlockList = [
  /[/\\]StudyNexus-main[/\\].*/,
  /[/\\]StudyNexus-Brand-Kit[/\\].*/,
];

const existingBlockList = config.resolver.blockList;
if (Array.isArray(existingBlockList)) {
  config.resolver.blockList = [...existingBlockList, ...referenceBlockList];
} else if (existingBlockList) {
  config.resolver.blockList = [existingBlockList, ...referenceBlockList];
} else {
  config.resolver.blockList = referenceBlockList;
}

// Support expo-sqlite wa-sqlite.wasm when previewing on web.
if (!config.resolver.assetExts.includes('wasm')) {
  config.resolver.assetExts.push('wasm');
}

module.exports = config;

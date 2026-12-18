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

module.exports = config;

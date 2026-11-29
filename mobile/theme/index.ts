// TideWise look, shared with the web pages (backend/src/main/resources/static/assets/tidewise.css).
// Palette from northern Ghana's smock (fugu) cloth: indigo dye, millet gold, baobab green, kola red.
// Built for a collector outdoors in bright sun: high contrast, large type, big touch targets.

export const colors = {
  indigo: '#1E2A5E',
  indigoDeep: '#151E45',
  ink: '#161C36',
  muted: '#5A6180',
  mist: '#E6E9F2',
  mistSoft: '#F3F5FA',
  millet: '#E2A31F',
  milletSoft: '#FBF0D6',
  baobab: '#2E7A4B',
  baobabSoft: '#E3F1E8',
  kola: '#B3261E',
  kolaSoft: '#FBE7E5',
  paper: '#FFFFFF',
  border: '#C9CEDF',
} as const;

export const fonts = {
  regular: 'BricolageGrotesque_400Regular',
  medium: 'BricolageGrotesque_500Medium',
  semibold: 'BricolageGrotesque_600SemiBold',
  bold: 'BricolageGrotesque_700Bold',
  heavy: 'BricolageGrotesque_800ExtraBold',
} as const;

export const space = { xs: 4, sm: 8, md: 12, lg: 16, xl: 20, xxl: 28, xxxl: 40 } as const;
export const radius = { sm: 8, md: 12, lg: 16, xl: 22, pill: 999 } as const;

/** Minimum height for main actions. The brief says at least 56dp; we go a little bigger. */
export const touch = { main: 60, secondary: 52, min: 48 } as const;

export const type = {
  hero: { fontFamily: fonts.heavy, fontSize: 40, lineHeight: 44, color: colors.ink },
  title: { fontFamily: fonts.bold, fontSize: 28, lineHeight: 32, color: colors.ink },
  heading: { fontFamily: fonts.bold, fontSize: 21, lineHeight: 26, color: colors.ink },
  body: { fontFamily: fonts.regular, fontSize: 18, lineHeight: 25, color: colors.ink },
  bodyStrong: { fontFamily: fonts.semibold, fontSize: 18, lineHeight: 25, color: colors.ink },
  label: { fontFamily: fonts.semibold, fontSize: 15, lineHeight: 20, color: colors.muted },
  small: { fontFamily: fonts.medium, fontSize: 15, lineHeight: 20, color: colors.muted },
  button: { fontFamily: fonts.bold, fontSize: 20, lineHeight: 24 },
} as const;

export const duration = { fast: 140, base: 240, slow: 360 } as const;
export const pressScale = 0.97;

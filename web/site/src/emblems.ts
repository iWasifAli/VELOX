declare const __BADGES__: Record<string, string>

export function emblemFor(make: string): string | undefined {
  return Object.prototype.hasOwnProperty.call(__BADGES__, make) ? __BADGES__[make] : undefined
}

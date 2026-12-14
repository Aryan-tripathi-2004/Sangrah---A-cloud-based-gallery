export const USERNAME_PATTERN = /^[a-zA-Z0-9._-]{3,24}$/;
export const USERNAME_MIN_LENGTH = 3;
export const USERNAME_MAX_LENGTH = 24;

export const USERNAME_RULE_HINT =
  'Use 3-24 characters with letters, numbers, dots, hyphens, or underscores.';

export const RESERVED_USERNAMES = new Set<string>([
  'admin',
  'administrator',
  'support',
  'sangrah',
  'system',
  'root',
  'api',
  'auth',
  'login',
  'signup',
  'register',
  'events',
  'gallery',
  'billing',
  'requests',
  'notifications',
  'settings',
  'profile',
  'about',
  'u',
]);

/**
 * Validates that a handle matches Sangrah's backend username format and is not reserved.
 */
export function isValidUsernameFormat(rawUsername: string | null | undefined): boolean {
  const trimmed = (rawUsername ?? '').trim();
  if (!USERNAME_PATTERN.test(trimmed)) {
    return false;
  }
  return !RESERVED_USERNAMES.has(trimmed.toLowerCase());
}

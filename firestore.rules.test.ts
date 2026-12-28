/**
 * Verification specification for firestore.rules against the Dirty Dozen payloads
 * documented in security_spec.md.
 *
 * Run with @firebase/rules-unit-testing when a local Firestore emulator is available.
 */
export const dirtyDozenCases = [
  { id: 1, name: 'Unauthenticated Create', expected: 'PERMISSION_DENIED' },
  { id: 2, name: 'Cross-User Read', expected: 'PERMISSION_DENIED' },
  { id: 3, name: 'Cross-User List', expected: 'PERMISSION_DENIED' },
  { id: 4, name: 'Unverified Email Write', expected: 'PERMISSION_DENIED' },
  { id: 5, name: 'Owner Spoofing', expected: 'PERMISSION_DENIED' },
  { id: 6, name: 'Shadow Field Injection', expected: 'PERMISSION_DENIED' },
  { id: 7, name: 'ID Poisoning', expected: 'PERMISSION_DENIED' },
  { id: 8, name: 'Content Resource Poisoning', expected: 'PERMISSION_DENIED' },
  { id: 9, name: 'Array Flood', expected: 'PERMISSION_DENIED' },
  { id: 10, name: 'Immutable Field Tampering', expected: 'PERMISSION_DENIED' },
  { id: 11, name: 'Forged Timestamp', expected: 'PERMISSION_DENIED' },
  { id: 12, name: 'Type Poisoning on Update', expected: 'PERMISSION_DENIED' },
] as const;

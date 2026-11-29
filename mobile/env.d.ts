// EXPO_PUBLIC_* values are inlined by Expo at bundle time from .env / .env.local.
declare namespace NodeJS {
  interface ProcessEnv {
    EXPO_PUBLIC_API_URL?: string;
  }
}

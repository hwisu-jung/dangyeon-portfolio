export interface AuthenticatedUser {
  uid: string;
  signInProvider?: string;
  email?: string;
}

export interface FirebaseTokenVerifier {
  verifyIdToken(idToken: string): Promise<AuthenticatedUser>;
}

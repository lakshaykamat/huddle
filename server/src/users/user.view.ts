export function publicUser(user: { _id: unknown; username: string; displayName: string; bio?: string; avatarPreset?: number; avatarFileId?: string }) {
  return { id: String(user._id), username: user.username, displayName: user.displayName, bio: user.bio,
    avatarPreset: user.avatarPreset, avatarFileId: user.avatarFileId };
}

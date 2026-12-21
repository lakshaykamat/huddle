import { ConflictException, Injectable, UnauthorizedException } from '@nestjs/common';
import { JwtService } from '@nestjs/jwt';
import { randomBytes, randomInt } from 'node:crypto';
import { InjectModel } from '@nestjs/mongoose';
import { Model } from 'mongoose';
import { User } from '../users/user.schema';
import { RefreshToken } from './refresh-token.schema';
import { LoginDto, RegisterDto } from './auth.dto';
import { hashPassword, hashToken, newRefreshToken, verifyPassword } from './credentials';

const REFRESH_LIFETIME_MS = 30 * 24 * 60 * 60 * 1000;

@Injectable()
export class AuthService {
  constructor(
    @InjectModel(User.name) private readonly users: Model<User>,
    @InjectModel(RefreshToken.name) private readonly refreshTokens: Model<RefreshToken>,
    private readonly jwt: JwtService,
  ) {}

  async register(dto: RegisterDto) {
    const passwordHash = await hashPassword(dto.password);
    const email = dto.email.trim().toLowerCase();
    const base = email.split('@')[0].replace(/[^a-z0-9_]/g, '_').slice(0, 30);
    const seed = base.length >= 3 ? base : 'user';
    const displayName = dto.displayName?.trim() || displayNameFromEmail(email);
    for (let attempt = 0; attempt < 5; attempt++) {
      const username = attempt === 0 ? seed : seed.slice(0, 21) + '_' + randomBytes(4).toString('hex');
      try {
        const user = await this.users.create({
          username, email, displayName,
          ...(dto.phoneNumber ? { phoneNumber: dto.phoneNumber } : {}),
          avatarPreset: dto.avatarPreset ?? randomInt(5), passwordHash,
        });
        return this.createSession(user._id.toString());
      } catch (error) {
        if (!isDuplicateKey(error)) throw error;
        const key = (error as { keyPattern?: Record<string, unknown> }).keyPattern;
        if (key?.email || await this.users.exists({ email })) throw new ConflictException('Email is already registered');
        if (key?.phoneNumber || (dto.phoneNumber && await this.users.exists({ phoneNumber: dto.phoneNumber })))
          throw new ConflictException('Phone number is already registered');
        if (key && !key.username) throw new ConflictException('Could not create account');
      }
    }
    throw new ConflictException('Could not generate a unique username. Please try again.');
  }

  async login(dto: LoginDto) {
    const email = dto.email.trim().toLowerCase();
    const user = await this.users.findOne({ email }).select('+passwordHash');
    if (!user || !await verifyPassword(dto.password, user.passwordHash)) {
      throw new UnauthorizedException('Invalid credentials');
    }
    return this.createSession(user._id.toString());
  }

  async refresh(token: string) {
    // Consuming the old token atomically prevents concurrent reuse.
    const stored = await this.refreshTokens.findOneAndDelete({
      tokenHash: hashToken(token),
      expiresAt: { $gt: new Date() },
    });
    if (!stored || !await this.users.exists({ _id: stored.userId })) {
      throw new UnauthorizedException('Invalid refresh token');
    }
    return this.createSession(stored.userId.toString());
  }

  async logout(token: string) {
    await this.refreshTokens.deleteOne({ tokenHash: hashToken(token) });
  }

  async verifyAccess(token: string): Promise<string> {
    return (await this.verifySession(token)).userId;
  }

  async verifySession(token: string): Promise<{ userId: string; expiresAt: number }> {
    try {
      const payload = await this.jwt.verifyAsync<{ sub: string; exp: number }>(token);
      if (!payload.exp || !/^[a-f0-9]{24}$/i.test(payload.sub) || !await this.users.exists({ _id: payload.sub })) {
        throw new Error('Unknown user');
      }
      return { userId: payload.sub, expiresAt: payload.exp * 1000 };
    } catch {
      throw new UnauthorizedException('Invalid access token');
    }
  }

  private async createSession(userId: string) {
    const refreshToken = newRefreshToken();
    const accessToken = await this.jwt.signAsync({ sub: userId });
    await this.refreshTokens.create({
      userId,
      tokenHash: hashToken(refreshToken),
      expiresAt: new Date(Date.now() + REFRESH_LIFETIME_MS),
    });
    return { accessToken, refreshToken };
  }
}

function displayNameFromEmail(email: string): string {
  const localPart = email.split('@')[0];
  const readable = localPart.replace(/[._+-]+/g, ' ').replace(/\s+/g, ' ').trim();
  return (readable || 'Huddle user').slice(0, 80);
}

export function isDuplicateKey(error: unknown): boolean {
  return typeof error === 'object' && error !== null && 'code' in error && error.code === 11000;
}

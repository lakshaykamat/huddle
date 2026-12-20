import { ConflictException, Injectable, UnauthorizedException } from '@nestjs/common';
import { JwtService } from '@nestjs/jwt';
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
    let user;
    try {
      user = await this.users.create({
        username: dto.username.toLowerCase(),
        email: dto.email?.toLowerCase(),
        displayName: dto.displayName,
        bio: dto.bio,
        passwordHash,
      });
    } catch (error) {
      if (isDuplicateKey(error)) throw new ConflictException('Username or email already exists');
      throw error;
    }
    return this.createSession(user._id.toString());
  }

  async login(dto: LoginDto) {
    const identifier = dto.identifier.trim().toLowerCase();
    const user = await this.users.findOne({
      $or: [{ username: identifier }, { email: identifier }],
    }).select('+passwordHash');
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

export function isDuplicateKey(error: unknown): boolean {
  return typeof error === 'object' && error !== null && 'code' in error && error.code === 11000;
}

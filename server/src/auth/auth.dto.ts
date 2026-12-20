import { IsEmail, IsOptional, IsString, Length, Matches, MaxLength } from 'class-validator';
import { Transform } from 'class-transformer';

export class RegisterDto {
  @IsString()
  @Matches(/^[a-zA-Z0-9_]{3,30}$/)
  username!: string;

  @IsOptional()
  @IsEmail()
  @MaxLength(254)
  email?: string;

  @IsString()
  @Transform(({ value }) => typeof value === 'string' ? value.trim() : value)
  @Length(1, 80)
  @Matches(/\S/)
  displayName!: string;

  @IsOptional()
  @IsString()
  @MaxLength(300)
  bio?: string;

  @IsString()
  @Length(8, 128)
  password!: string;
}

export class LoginDto {
  @IsString()
  @Length(1, 254)
  identifier!: string;

  @IsString()
  @Length(1, 128)
  password!: string;
}

export class RefreshDto {
  @IsString()
  @Length(1, 256)
  refreshToken!: string;
}

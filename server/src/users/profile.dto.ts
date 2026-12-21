import { Transform } from 'class-transformer';
import { IsInt, IsOptional, IsString, Length, Matches, Max, MaxLength, Min, ValidateIf } from 'class-validator';

export class UpdateProfileDto {
  @IsOptional()
  @ValidateIf((_object, value) => value !== '')
  @IsString()
  @Transform(({ value }) => typeof value === 'string' ? value.replace(/[\s().-]/g, '') : value)
  @Matches(/^\+[1-9]\d{7,14}$/)
  phoneNumber?: string;

  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(4)
  avatarPreset?: number;

  @IsOptional()
  @IsString()
  @Transform(({ value }) => typeof value === 'string' ? value.trim().toLowerCase() : value)
  @Length(3, 30)
  @Matches(/^[a-z0-9_]+$/)
  username?: string;

  @IsOptional()
  @IsString()
  @Transform(({ value }) => typeof value === 'string' ? value.trim() : value)
  @Length(1, 80)
  @Matches(/\S/)
  displayName?: string;

  @IsOptional()
  @IsString()
  @MaxLength(300)
  bio?: string;
}

import { IsBoolean, IsIn, IsInt, IsMongoId, IsOptional } from 'class-validator';

export class CreateConversationDto {
  @IsMongoId()
  userId!: string;
}

export class ConversationPreferencesDto {
  @IsOptional()
  @IsInt()
  @IsIn([0, 60, 480, 1440, 10080])
  muteForMinutes?: number;

  @IsOptional()
  @IsBoolean()
  archived?: boolean;
}

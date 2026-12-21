import { BadRequestException, Injectable, NotFoundException } from '@nestjs/common';
import { InjectConnection } from '@nestjs/mongoose';
import { mongo, Connection, Types } from 'mongoose';
import { Request, Response } from 'express';
import { Transform, Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import multer, { StorageEngine } from 'multer';
import sharp from 'sharp';

export const MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024;
export const ATTACHMENT_BUCKET = 'attachments';
export const MAX_PROFILE_IMAGE_BYTES = 5 * 1024 * 1024;
const MAX_PROFILE_IMAGE_PIXELS = 40_000_000;

export interface Attachment {
  fileId: string;
  name: string;
  mimeType: string;
  size: number;
  kind: 'image' | 'video' | 'document' | 'voice';
}

interface StoredFile extends Express.Multer.File {
  attachment?: Attachment;
}

@Injectable()
export class AttachmentStorage implements StorageEngine {
  private readonly bucket: mongo.GridFSBucket;

  constructor(@InjectConnection() connection: Connection) {
    if (!connection.db) throw new Error('MongoDB connection is not ready');
    this.bucket = new mongo.GridFSBucket(connection.db, { bucketName: ATTACHMENT_BUCKET });
  }

  createUploadMiddleware() {
    return multer({
      storage: this,
      limits: { fileSize: MAX_ATTACHMENT_BYTES, files: 1, fields: 3 },
    }).single('file');
  }

  attachment(file: Express.Multer.File | undefined): Attachment {
    const stored = file as StoredFile | undefined;
    if (!stored?.attachment) throw new BadRequestException('A file of up to 25 MB is required');
    return stored.attachment;
  }

  async stream(fileId: string): Promise<Readable> {
    const id = parseFileId(fileId);
    const exists = await this.bucket.find({ _id: id }, { limit: 1 }).hasNext();
    if (!exists) throw new NotFoundException('Attachment not found');
    return this.bucket.openDownloadStream(id);
  }

  async copy(attachment: Attachment): Promise<Attachment> {
    const id = new Types.ObjectId();
    const upload = this.bucket.openUploadStreamWithId(id, attachment.name, {
      metadata: { originalName: attachment.name, mimeType: attachment.mimeType },
    });
    try {
      await pipeline(await this.stream(attachment.fileId), upload);
      return { ...attachment, fileId: String(id) };
    } catch (error) {
      await this.remove(String(id));
      throw error;
    }
  }

  async storeProfileImage(bytes: Buffer, mimeType: string): Promise<string> {
    if (!bytes.length || bytes.length > MAX_PROFILE_IMAGE_BYTES) {
      throw new BadRequestException('Profile pictures must be 5 MB or smaller');
    }
    const expectedFormats: Record<string, string> = {
      'image/jpeg': 'jpeg', 'image/png': 'png', 'image/webp': 'webp',
    };
    const expected = expectedFormats[mimeType];
    if (!expected) throw new BadRequestException('Use a JPEG, PNG, or WebP image');

    let optimized: Buffer;
    try {
      const image = sharp(bytes, { limitInputPixels: MAX_PROFILE_IMAGE_PIXELS, failOn: 'error' });
      const metadata = await image.metadata();
      if (metadata.format !== expected || !metadata.width || !metadata.height ||
          metadata.width * metadata.height > MAX_PROFILE_IMAGE_PIXELS || (metadata.pages ?? 1) > 1) {
        throw new BadRequestException('The selected file is not a supported still image');
      }
      optimized = await image.rotate().resize(512, 512, { fit: 'cover' }).webp({ quality: 82 }).toBuffer();
    } catch (error) {
      if (error instanceof BadRequestException) throw error;
      throw new BadRequestException('The selected image could not be processed');
    }

    const id = new Types.ObjectId();
    const upload = this.bucket.openUploadStreamWithId(id, 'profile.webp', {
      metadata: { purpose: 'profile-picture', contentType: 'image/webp' },
    });
    try {
      await pipeline(Readable.from(optimized), upload);
      return String(id);
    } catch (error) {
      await this.remove(String(id));
      throw error;
    }
  }

  async profileImage(fileId: string): Promise<Readable> {
    const id = parseFileId(fileId);
    const file = await this.bucket.find({ _id: id, 'metadata.purpose': 'profile-picture' }, { limit: 1 }).next();
    if (!file) throw new NotFoundException('Profile picture not found');
    return this.bucket.openDownloadStream(id);
  }

  async remove(fileId: string) {
    let id: Types.ObjectId;
    try { id = parseFileId(fileId); } catch { return; }
    if (await this.bucket.find({ _id: id }, { limit: 1 }).hasNext()) await this.bucket.delete(id);
  }

  _handleFile(_request: Request, file: Express.Multer.File, callback: (error?: Error | null, info?: Partial<Express.Multer.File>) => void) {
    const id = new Types.ObjectId();
    const name = safeName(file.originalname);
    const chunks: Buffer[] = [];
    let size = 0;
    const validator = new Transform({
      transform(chunk: Buffer, _encoding, done) {
        size += chunk.length;
        chunks.push(Buffer.from(chunk));
        done(null, chunk);
      },
    });
    const upload = this.bucket.openUploadStreamWithId(id, name, {
      metadata: { originalName: name, mimeType: file.mimetype },
    });

    pipeline(file.stream, validator, upload).then(async () => {
      const bytes = Buffer.concat(chunks, size);
      const kind = identify(bytes, file.mimetype);
      if (!size || size > MAX_ATTACHMENT_BYTES || !kind) {
        await this.remove(String(id));
        callback(new BadRequestException(!kind ? 'Unsupported file type' : 'A file of up to 25 MB is required'));
        return;
      }
      callback(null, {
        size,
        attachment: { fileId: String(id), name, mimeType: file.mimetype, size, kind },
      } as Partial<StoredFile>);
    }).catch(async (error: unknown) => {
      await this.remove(String(id));
      callback(error instanceof Error ? error : new Error('Attachment upload failed'));
    });
  }

  _removeFile(_request: Request, file: Express.Multer.File & { attachment?: Attachment }, callback: (error: Error | null) => void) {
    if (!file.attachment) return callback(null);
    this.remove(file.attachment.fileId).then(() => callback(null), (error: Error) => callback(error));
  }

}

function parseFileId(fileId: string) {
  if (!Types.ObjectId.isValid(fileId) || fileId.length !== 24) throw new NotFoundException('Attachment not found');
  return new Types.ObjectId(fileId);
}

function safeName(value: string) {
  return value.replace(/[\\/\x00-\x1f\x7f]/g, '_').slice(0, 180) || 'attachment';
}

// Check the file signature as well as the declared MIME type.
function identify(bytes: Buffer, mime: string): Attachment['kind'] | null {
  const starts = (hex: string) => bytes.subarray(0, hex.length / 2).equals(Buffer.from(hex, 'hex'));
  const ascii = (start: number, end: number) => bytes.toString('ascii', start, end);
  if ((mime === 'image/jpeg' && starts('ffd8ff')) ||
      (mime === 'image/png' && starts('89504e470d0a1a0a')) ||
      (mime === 'image/webp' && ascii(0, 4) === 'RIFF' && ascii(8, 12) === 'WEBP') ||
      (mime === 'image/gif' && ['GIF87a', 'GIF89a'].includes(ascii(0, 6)))) return 'image';
  if ((mime === 'video/mp4' && ascii(4, 8) === 'ftyp') ||
      (mime === 'video/webm' && starts('1a45dfa3'))) return 'video';
  if (mime === 'application/pdf' && ascii(0, 5) === '%PDF-') return 'document';
  const officeEntries: Record<string, string> = {
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document': 'word/document.xml',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet': 'xl/workbook.xml',
    'application/vnd.openxmlformats-officedocument.presentationml.presentation': 'ppt/presentation.xml',
  };
  const entry = officeEntries[mime];
  if (entry && starts('504b0304') && bytes.includes('[Content_Types].xml') && bytes.includes(entry)) return 'document';
  if (mime === 'text/plain' && !bytes.includes(0)) {
    try {
      new TextDecoder('utf-8', { fatal: true }).decode(bytes);
      return 'document';
    } catch { return null; }
  }
  if (((mime === 'audio/mp4' || mime === 'audio/m4a' || mime === 'audio/x-m4a') && ascii(4, 8) === 'ftyp') ||
      ((mime === 'audio/ogg' || mime === 'audio/opus') && ascii(0, 4) === 'OggS') ||
      (mime === 'audio/mpeg' && (ascii(0, 3) === 'ID3' || (bytes[0] === 0xff && (bytes[1] & 0xe0) === 0xe0)))) return 'voice';
  return null;
}

export function runAttachmentUpload(middleware: ReturnType<AttachmentStorage['createUploadMiddleware']>, request: Request, response: Response) {
  return new Promise<void>((resolve, reject) => middleware(request, response, error => error ? reject(error) : resolve()));
}

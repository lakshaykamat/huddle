export interface Environment {
  PORT: number;
  MONGODB_URI: string;
  JWT_SECRET: string;
  FCM_ENABLED: string;
  FCM_PROJECT_ID?: string;
  ATTACHMENT_DIR?: string;
}

export function validateEnvironment(values: Record<string, unknown>): Environment {
  const port = Number(values.PORT ?? 3000);
  const uri = String(values.MONGODB_URI ?? 'mongodb://127.0.0.1:27017/huddle');
  const secret = String(values.JWT_SECRET ?? '');

  if (!Number.isInteger(port) || port < 1 || port > 65535) {
    throw new Error('PORT must be an integer between 1 and 65535');
  }
  if (!/^mongodb(\+srv)?:\/\//.test(uri)) {
    throw new Error('MONGODB_URI must be a MongoDB connection string');
  }
  if (secret.length < 32) {
    throw new Error('JWT_SECRET must contain at least 32 characters');
  }
  const fcm = String(values.FCM_ENABLED ?? 'false');
  if (!['true', 'false'].includes(fcm)) throw new Error('FCM_ENABLED must be true or false');
  return {
    PORT: port, MONGODB_URI: uri, JWT_SECRET: secret, FCM_ENABLED: fcm,
    FCM_PROJECT_ID: values.FCM_PROJECT_ID ? String(values.FCM_PROJECT_ID) : undefined,
    ATTACHMENT_DIR: values.ATTACHMENT_DIR ? String(values.ATTACHMENT_DIR) : undefined,
  };
}

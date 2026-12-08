import { Router } from 'express';
import { sendOk } from '../envelope.js';
import { signToken } from '../middleware/auth.js';
import { ctxOf } from './helpers.js';

export function authRoutes({ backends, config }) {
  const r = Router();

  r.post('/auth/register', async (req, res) => {
    const { email, password, full_name } = req.body;
    const { user } = await backends.call('user', 'Register', { email, password, full_name }, ctxOf(res));
    sendOk(res, user, 201);
  });

  r.post('/auth/login', async (req, res) => {
    const { email, password } = req.body;
    const { user } = await backends.call('user', 'Login', { email, password }, ctxOf(res));
    sendOk(res, { token: signToken(user.id, config.jwtSecret), user });
  });

  r.get('/me', async (req, res) => {
    const { user } = await backends.call('user', 'GetUser', { id: req.userId }, ctxOf(res));
    sendOk(res, user);
  });

  return r;
}

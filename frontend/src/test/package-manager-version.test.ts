import { describe, expect, it } from 'vitest';
import packageRaw from '../../package.json?raw';
import lockfileRaw from '../../pnpm-lock.yaml?raw';

/**
 * Fija el pin de pnpm y la coherencia del lockfile que cierran la alerta
 * GHSA-jg5c-8mvg-5wph (global-virtual-store escape): el rango afectado es
 * >=12.0.0 <12.10.0 y el workflow de CI toma la versión de `packageManager`.
 */
const packageManager = (JSON.parse(packageRaw) as { packageManager?: string }).packageManager ?? '';
const partes = /^pnpm@(\d+)\.(\d+)\.(\d+)/.exec(packageManager);
const version = partes ? `${partes[1]}.${partes[2]}.${partes[3]}` : '';

describe('pnpm fijado y lockfile coherente (GHSA-jg5c-8mvg-5wph)', () => {
  it('fija pnpm >= 12.10.0 en packageManager', () => {
    expect(partes).not.toBeNull();

    const mayor = Number(partes?.[1] ?? 0);
    const menor = Number(partes?.[2] ?? 0);
    const parche = Number(partes?.[3] ?? 0);
    const alMenos = mayor > 12 || (mayor === 12 && (menor > 10 || (menor === 10 && parche >= 0)));

    expect(alMenos).toBe(true);
  });

  it('el lockfile declara la misma versión en packageManagerDependencies y packages/snapshots', () => {
    expect(lockfileRaw).toMatch(
      new RegExp(
        `packageManagerDependencies:[\\s\\S]*?pnpm:[\\s\\S]*?specifier: ${version}[\\s\\S]*?version: ${version}`,
      ),
    );
    expect(lockfileRaw).toContain(`pnpm@${version}:`);
    expect(lockfileRaw).toContain(`'@pnpm/exe.linux-x64@${version}':`);
  });
});

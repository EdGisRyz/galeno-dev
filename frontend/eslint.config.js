import js from '@eslint/js'
import globals from 'globals'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import tseslint from 'typescript-eslint'
import { defineConfig, globalIgnores } from 'eslint/config'

// Guardarraíl del HTTP (GAL-Front001 sección 2), ejecutable desde la tarea F8b de
// `odd/tasks/frontend-citas-expediente.md`.
//
// El camino obligatorio es componente → hook (`*.queries.ts`) → `*.service.ts` → `api`.
// `src/lib/axios.ts` es el único módulo que crea instancias de Axios, y la instancia se importa
// SOLO desde la capa de servicio. Cuando una página o un componente usa `api` directamente, las
// rutas, el contrato y el tratamiento de errores se reparten por la interfaz, y cada prueba de
// pantalla acaba doblando el transporte en vez de hablar con un servicio.
//
// La regla nombra `api` y `authApi` —las dos instancias— y no el módulo completo: el resto de sus
// exportaciones son la fontanería de la sesión (`conectarSesionHttp`, `PuenteSesion`) y las bases
// configuradas, y el sentido único de dependencias store → service → axios (ver el comentario de
// `src/lib/axios.ts`) exige que el store pueda registrar el puente sin pasar por un servicio.
const MENSAJE_INSTANCIA_HTTP =
  'La instancia HTTP (`api` / `authApi`) solo se importa desde un `*.service.ts`. ' +
  'El camino es componente → hook (`*.queries.ts`) → `*.service.ts` → `api`. ' +
  'Mueve la llamada a un servicio (`src/features/<módulo>/<módulo>.service.ts`) y consume ese ' +
  'servicio desde un hook: si una página o un componente llama a `api`, las rutas y el manejo de ' +
  'errores quedan repartidos por la interfaz y solo se pueden probar doblando el transporte.'

const INSTANCIAS_HTTP = ['api', 'authApi']

export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      js.configs.recommended,
      tseslint.configs.recommended,
      reactHooks.configs.flat.recommended,
      reactRefresh.configs.vite,
    ],
    languageOptions: {
      globals: globals.browser,
    },
    rules: {
      // `warn` a propósito y por ahora: la regla se enciende mientras siguen en pie los
      // infractores de otras tareas (las páginas que llaman a `api` a pelo), así que un `error`
      // dejaría `pnpm lint` en rojo y ensuciaría la verificación de cualquier trabajo en curso.
      // Con `warn` el aviso aparece al escribir y en la salida del lint sin romper el árbol.
      // Pendiente declarado: pasa a `error` en cuanto la lista de infractores (ver la nota de la
      // tarea F8b) quede vacía; entonces esta línea cambia y nada más.
      'no-restricted-imports': [
        'warn',
        {
          paths: [
            {
              name: '@/lib/axios',
              importNames: INSTANCIAS_HTTP,
              message: MENSAJE_INSTANCIA_HTTP,
            },
          ],
          patterns: [
            {
              // Misma falta por ruta relativa (`../../lib/axios`, `../lib/axios`). El grupo exige
              // el `../` inicial a propósito: sin él también casaría con el alias `@/lib/axios` y
              // cada infracción saldría dos veces.
              group: ['**/../lib/axios'],
              importNames: INSTANCIAS_HTTP,
              message: MENSAJE_INSTANCIA_HTTP,
            },
          ],
        },
      ],
    },
  },
  {
    // Excepción declarada y justificada: la capa de servicio es el único consumidor legítimo de
    // la instancia en código de aplicación. Es el destino que la regla recomienda.
    files: ['**/*.service.ts'],
    rules: {
      'no-restricted-imports': 'off',
    },
  },
  {
    // Excepción declarada y justificada: las pruebas del cliente HTTP y del adaptador de mocks
    // necesitan la instancia real (comprobarla, interceptarla o sustituir el transporte), y esa es
    // justamente la cosa que se está probando. No hay código de producción aquí.
    files: ['src/test/**/*.{ts,tsx}'],
    rules: {
      'no-restricted-imports': 'off',
    },
  },
])

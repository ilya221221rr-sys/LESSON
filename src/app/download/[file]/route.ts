import { readFile } from "node:fs/promises";
import path from "node:path";

export const dynamic = "force-dynamic";

const FILES: Record<string, { name: string; type: string }> = {
  apk: { name: "dnevnik-plus.apk", type: "application/vnd.android.package-archive" },
  source: { name: "dnevnik-plus-source.zip", type: "application/zip" },
};

export async function GET(_req: Request, ctx: { params: Promise<{ file: string }> }) {
  const { file } = await ctx.params;
  const meta = FILES[file];
  if (!meta) return new Response("Not found", { status: 404 });
  try {
    const buf = await readFile(path.join(process.cwd(), "public", meta.name));
    return new Response(new Uint8Array(buf), {
      headers: {
        "Content-Type": meta.type,
        "Content-Disposition": `attachment; filename="${meta.name}"`,
        "Content-Length": String(buf.length),
        "Cache-Control": "no-store",
      },
    });
  } catch {
    return new Response("File not found", { status: 404 });
  }
}

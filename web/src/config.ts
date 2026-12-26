/** Settings that differ between environments. The web server writes them, so one build fits all. */
export interface Config {
  issuer: string;
  /** Says on every screen that the data is not real. */
  sampleData: boolean;
}

export async function loadConfig(): Promise<Config> {
  const response = await fetch('/config.json');
  if (!response.ok) throw new Error(`The settings could not be loaded (${response.status}).`);
  return (await response.json()) as Config;
}

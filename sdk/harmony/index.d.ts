export declare function abiVersion(): number;
export declare function version(): string;
export declare function init(configJson?: string): string;
export declare function call(action: string, paramsJson?: string): Promise<string>;
export declare function callSync(action: string, paramsJson?: string): string;
export declare function startHttp(bindAddr?: string, staticDir?: string, capsJson?: string): string;
export declare function reviveMedia(): void;
export declare function shutdown(): void;

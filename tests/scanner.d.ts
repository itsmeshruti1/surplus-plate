declare class Html5Qrcode {
    constructor(elementId: string);
    start(camera: {facingMode: string}, config: {fps: number, qrbox: {width: number, height: number}},
          success: (text: string) => void, failure: () => void): Promise<void>;
    stop(): Promise<void>;
}
interface Window { Html5Qrcode?: typeof Html5Qrcode }
interface Window {
  surplusCatalog:Record<string,Record<string,string>>;
  surplusCatalogVersion:string;
  SurplusI18n: {
    readonly locale: string;
    t(key:string, args?:unknown[]):string;
    text(element:Node, key:string, args?:unknown[] | (()=>unknown[])):void;
    attr(element:Element, name:string, key:string):void;
    number(element:Element, value:number):void;
    formatNumber(value:number):string;
    system(element:Element, message:string):void;
    select(locale:string):void;
    release(element:Element):void;
  }
}

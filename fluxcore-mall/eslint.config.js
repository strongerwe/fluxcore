import js from "@eslint/js";
import vue from "eslint-plugin-vue";
import ts from "typescript-eslint";
export default [
  js.configs.recommended,
  { rules: { "no-alert": "error" } },
  ...ts.configs.recommended,
  ...vue.configs["flat/essential"],
  {
    files: ["**/*.vue"],
    languageOptions: { parserOptions: { parser: ts.parser } },
  },
];

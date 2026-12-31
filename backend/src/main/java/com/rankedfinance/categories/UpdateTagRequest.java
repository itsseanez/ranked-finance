package com.rankedfinance.categories;

/** Renames or recolors a tag; a null field is left as it is, and one of them must be set. */
public record UpdateTagRequest(String name, String color) {}

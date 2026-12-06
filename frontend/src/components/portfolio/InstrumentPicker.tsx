import React, { useCallback, useEffect, useId, useMemo, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Check, ChevronDown, Loader2, Search, X } from 'lucide-react';
import { getApiErrorMessage } from '../../api/baseApi.ts';
import { useFindInstrumentsQuery } from '../../api/marketApi.ts';
import { useDebouncedValue } from '../../hooks/useDebouncedValue.ts';
import { useDismissOnOutside } from '../../hooks/useDismissOnOutside.ts';
import { partitionInstruments } from '../../utils/instrumentSearch.ts';
import { getInstrumentDisplayName, isTradeableInstrument } from '../../utils/domain/assets.ts';
import type { InstrumentResponse } from '../../types/instrument.ts';
import { FieldLabel } from '../common/FormFields.tsx';

interface InstrumentPickerProps {
  effectiveInstrumentId: string;
  selectedInstrument?: InstrumentResponse | null;
  cachedInstruments: InstrumentResponse[];
  ownedInstrumentIds: Set<string>;
  ownedSymbols: Set<string>;
  onSelectInstrument: (inst: InstrumentResponse) => void;
  onError: (message: string) => void;
}

export const InstrumentPicker: React.FC<InstrumentPickerProps> = ({
  effectiveInstrumentId,
  selectedInstrument,
  cachedInstruments,
  ownedInstrumentIds,
  ownedSymbols,
  onSelectInstrument,
  onError,
}) => {
  const { t } = useTranslation();
  const listboxId = useId();
  const [searchQuery, setSearchQuery] = useState('');
  const [isPickerOpen, setIsPickerOpen] = useState(false);
  const [highlightedIndex, setHighlightedIndex] = useState(0);
  const pickerRef = useRef<HTMLDivElement>(null);

  const trimmedQuery = searchQuery.trim();
  const debouncedQuery = useDebouncedValue(trimmedQuery, 250);
  const { data: catalogData, isFetching, error: catalogError } = useFindInstrumentsQuery(debouncedQuery);
  const catalogInstruments = useMemo(
    () => (catalogData ?? []).filter(isTradeableInstrument),
    [catalogData]
  );
  const loadingCatalog = trimmedQuery !== '' && (debouncedQuery !== trimmedQuery || isFetching);

  const { yourInstruments, allInstruments } = useMemo(
    () =>
      partitionInstruments({
        catalogInstruments,
        ownedInstruments: cachedInstruments,
        ownedInstrumentIds,
        ownedSymbols,
        query: searchQuery,
      }),
    [catalogInstruments, cachedInstruments, ownedInstrumentIds, ownedSymbols, searchQuery]
  );

  const combinedList = [...yourInstruments, ...allInstruments];

  const closePicker = useCallback(() => setIsPickerOpen(false), []);
  useDismissOnOutside(pickerRef, isPickerOpen, closePicker);

  useEffect(() => {
    if (catalogError) {
      const message = getApiErrorMessage(catalogError, '');
      onError(t(message, { defaultValue: message }));
    }
  }, [catalogError, t, onError]);

  const selectAndClose = (inst: InstrumentResponse) => {
    onSelectInstrument(inst);
    setIsPickerOpen(false);
  };

  const handleSearchQueryChange = (val: string) => {
    setSearchQuery(val);
    setHighlightedIndex(0);
  };

  const handlePickerKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      e.stopPropagation();
      setIsPickerOpen(false);
      return;
    }
    if (combinedList.length === 0) return;
    if (e.key === 'ArrowDown') {
      e.preventDefault();
      setHighlightedIndex((prev) => (prev + 1) % combinedList.length);
    } else if (e.key === 'ArrowUp') {
      e.preventDefault();
      setHighlightedIndex((prev) => (prev - 1 + combinedList.length) % combinedList.length);
    } else if (e.key === 'Enter') {
      e.preventDefault();
      const targetInst = combinedList[highlightedIndex];
      if (targetInst) selectAndClose(targetInst);
    }
  };

  const renderGroup = (title: string, items: InstrumentResponse[], offset: number) => {
    if (items.length === 0) return null;
    return (
      <div>
        <div className="px-3 py-1.5 text-[10px] uppercase font-semibold text-zinc-400 bg-zinc-800/40 tracking-wider">
          {title}
        </div>
        {items.map((inst, idx) => {
          const itemIndex = offset + idx;
          const isSelected = inst.id === effectiveInstrumentId;
          const isHighlighted = highlightedIndex === itemIndex;
          return (
            <button
              key={inst.id}
              id={`${listboxId}-opt-${itemIndex}`}
              role="option"
              aria-selected={isSelected}
              type="button"
              onClick={() => selectAndClose(inst)}
              onMouseEnter={() => setHighlightedIndex(itemIndex)}
              className={`w-full text-left px-3 py-2 text-xs flex items-center justify-between transition focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-emerald-400/80 ${
                isSelected ? 'text-emerald-400 font-medium' : 'text-zinc-200'
              } ${isHighlighted ? 'bg-zinc-800' : 'hover:bg-zinc-800/60'}`}
            >
              <div className="truncate mr-2">
                <span className="font-mono font-semibold">{inst.symbol}</span>
                <span className="text-zinc-400 ml-2">{getInstrumentDisplayName(inst, t)}</span>
              </div>
              <div className="flex items-center gap-2 shrink-0">
                <span className="text-[10px] text-zinc-400 font-mono uppercase">
                  {inst.type} · {inst.currency}
                </span>
                {isSelected && <Check className="w-3.5 h-3.5 text-emerald-400" />}
              </div>
            </button>
          );
        })}
      </div>
    );
  };

  return (
    <div className="relative" ref={pickerRef}>
      <FieldLabel>
        {t('transactionModal.instrument')}
      </FieldLabel>
      <button
        type="button"
        aria-haspopup="listbox"
        aria-expanded={isPickerOpen}
        aria-controls={isPickerOpen ? listboxId : undefined}
        onClick={() => {
          setIsPickerOpen((prev) => {
            if (!prev) setHighlightedIndex(0);
            return !prev;
          });
        }}
        className="w-full flex items-center justify-between bg-zinc-900 border border-zinc-800 rounded-lg px-3 py-2 text-xs text-zinc-100 font-sans focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/75 focus-visible:border-emerald-400 transition cursor-pointer"
      >
        <span className="truncate">
          {selectedInstrument
            ? `${selectedInstrument.symbol} — ${getInstrumentDisplayName(selectedInstrument, t)} (${selectedInstrument.currency})`
            : t('transactionModal.selectInstrument')}
        </span>
        <ChevronDown
          className={`w-3.5 h-3.5 text-zinc-400 transition-transform shrink-0 ml-2 ${isPickerOpen ? 'rotate-180' : ''}`}
          aria-hidden="true"
        />
      </button>

      {isPickerOpen && (
        <div className="absolute left-0 right-0 top-full mt-1 z-30 bg-card border border-zinc-700/80 rounded-lg shadow-2xl overflow-hidden flex flex-col max-h-60">
          <div className="p-2 border-b border-zinc-800 flex items-center gap-2 bg-panel shrink-0">
            {loadingCatalog ? (
              <Loader2 className="w-3.5 h-3.5 text-zinc-400 animate-spin shrink-0" />
            ) : (
              <Search className="w-3.5 h-3.5 text-zinc-400 shrink-0" />
            )}
            <input
              type="text"
              role="combobox"
              aria-expanded={isPickerOpen}
              aria-controls={listboxId}
              aria-activedescendant={
                combinedList[highlightedIndex] ? `${listboxId}-opt-${highlightedIndex}` : undefined
              }
              aria-label={t('transactionModal.searchInstrumentPlaceholder')}
              value={searchQuery}
              onChange={(e) => handleSearchQueryChange(e.target.value)}
              onKeyDown={handlePickerKeyDown}
              placeholder={t('transactionModal.searchInstrumentPlaceholder')}
              className="w-full bg-transparent text-xs text-zinc-100 placeholder:text-zinc-400 focus:outline-none font-sans"
              autoFocus
            />
            {searchQuery && (
              <button
                type="button"
                aria-label={t('common.close')}
                onClick={() => handleSearchQueryChange('')}
                className="text-zinc-400 hover:text-zinc-200 p-0.5 rounded focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-400/80"
              >
                <X className="w-3 h-3" />
              </button>
            )}
          </div>

          <div
            id={listboxId}
            role="listbox"
            className="overflow-y-auto flex-1 divide-y divide-zinc-800/40"
          >
            {combinedList.length === 0 ? (
              <div className="p-4 text-center text-xs text-zinc-400">
                {loadingCatalog
                  ? t('transactionModal.loadingCatalog')
                  : t('transactionModal.noInstrumentsFound')}
              </div>
            ) : (
              <>
                {renderGroup(t('transactionModal.yourInstruments'), yourInstruments, 0)}
                {renderGroup(t('transactionModal.allInstruments'), allInstruments, yourInstruments.length)}
              </>
            )}
          </div>
        </div>
      )}
    </div>
  );
};

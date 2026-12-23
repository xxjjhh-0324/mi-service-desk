package com.xiaomi.service;

import com.xiaomi.dao.PartDao;
import com.xiaomi.dao.ServiceTypeDao;
import com.xiaomi.dao.SlotDao;
import com.xiaomi.dao.StoreDao;
import com.xiaomi.model.ServiceType;
import com.xiaomi.model.SlotRow;
import com.xiaomi.model.SlotView;
import com.xiaomi.model.Store;
import com.xiaomi.model.StoreView;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 门店、服务类型、时段查询。
 */
public class CatalogServiceImpl implements CatalogService {

    /** 可预约窗口：今天起 7 天。 */
    private static final int WINDOW_DAYS = 7;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final StoreDao storeDao;
    private final ServiceTypeDao serviceTypeDao;
    private final SlotDao slotDao;
    private final PartDao partDao;

    public CatalogServiceImpl(StoreDao storeDao, ServiceTypeDao serviceTypeDao, SlotDao slotDao, PartDao partDao) {
        this.storeDao = storeDao;
        this.serviceTypeDao = serviceTypeDao;
        this.slotDao = slotDao;
        this.partDao = partDao;
    }

    /**
     * 门店列表。备件与服务的对应关系没有建模，所以按门店判断：该店有备件可用量（qty - reserved）为 0 就给提示，
     * 只提示不阻断预约（BR-07）。
     */
    public List<StoreView> stores() {
        return storeDao.findAll().stream()
                .map(store -> new StoreView(store.id(), store.name(), store.address(), store.openTime(),
                        store.closeTime(), store.slotMinutes(), hasShortage(store.id())))
                .toList();
    }

    private boolean hasShortage(long storeId) {
        return partDao.listStock(storeId).stream().anyMatch(stock -> stock.available() <= 0);
    }

    public List<ServiceType> services() {
        return serviceTypeDao.findAll();
    }

    public SlotsResult slots(long storeId, String dateText) {
        Store store = storeDao.findById(storeId)
                .orElseThrow(() -> ApiException.notFound("门店不存在"));

        LocalDate date = parseDate(dateText);
        LocalDate today = LocalDate.now(ZONE);
        if (date.isBefore(today) || !date.isBefore(today.plusDays(WINDOW_DAYS))) {
            throw ApiException.badRequest("日期超出可预约窗口（今天起 " + WINDOW_DAYS + " 天）");
        }

        LocalDateTime now = LocalDateTime.now(ZONE);
        List<SlotView> slots = slotDao.findByStoreAndDate(storeId, date).stream()
                .map(row -> toView(row, now))
                .toList();
        return new SlotsResult(store.id(), store.name(), date.toString(), slots);
    }

    private SlotView toView(SlotRow row, LocalDateTime now) {
        int remaining = row.capacity() - row.booked();
        boolean available = remaining > 0 && row.start().isAfter(now);
        return new SlotView(
                row.start().atZone(ZONE).format(ISO),
                row.capacity(),
                row.booked(),
                remaining,
                available);
    }

    private LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            throw ApiException.badRequest("缺少 date 参数，格式 yyyy-MM-dd");
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("date 格式应为 yyyy-MM-dd");
        }
    }
}
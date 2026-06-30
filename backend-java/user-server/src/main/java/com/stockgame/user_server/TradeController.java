package com.stockgame.user_server;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/trade")
@CrossOrigin(origins = "*")
public class TradeController {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private UserStockRepository userStockRepository;

    // 💡 초기 상장가 (10배 상한선 계산을 위한 기준점)
    private final int BASE_PRICE = 100000;

    // 💡 노란색 경고(Type Safety) 제거
    @SuppressWarnings("unchecked")
    private int getCurrentStockPrice(String stockCode, int turn) {
        try {
            RestTemplate restTemplate = new RestTemplate();
            String pythonUrl = "http://localhost:8000/prices?turn=" + turn;
            Map<String, Object> response = restTemplate.getForObject(pythonUrl, Map.class);
            List<Map<String, Object>> stocks = (List<Map<String, Object>>) response.get("stocks");

            for (Map<String, Object> s : stocks) {
                if (s.get("stock_code").equals(stockCode)) {
                    int fetchedPrice = ((Number) s.get("price")).intValue();
                    // 💡 최대 10배(1,000,000) 이상으로 가격이 올라가지 않게 제한
                    return Math.min(fetchedPrice, BASE_PRICE * 10);
                }
            }
            return BASE_PRICE;
        } catch (Exception e) {
            return BASE_PRICE;
        }
    }

    @PostMapping("/buy")
    @Transactional
    public String buyStock(@RequestParam Long userId, @RequestParam String stockCode, @RequestParam int quantity) {
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("유저 없음"));
        int currentPrice = getCurrentStockPrice(stockCode, user.getTurn());
        long totalPrice = (long) currentPrice * quantity; // 오버플로우 방지용 long 형변환

        if (user.getBalance() < totalPrice)
            return "잔액 부족";

        user.setBalance(user.getBalance() - totalPrice);

        // 💡 주식을 샀으므로 무지성 스킵 카운트 0으로 초기화
        user.setSkipCount(0);
        userRepository.save(user);

        UserStock stock = userStockRepository.findByUserIdAndStockCode(userId, stockCode).orElseGet(() -> {
            UserStock ns = new UserStock();
            ns.setUserId(userId);
            ns.setStockCode(stockCode);
            ns.setQuantity(0);
            ns.setAveragePrice(0);
            return ns;
        });

        long totalCost = ((long) stock.getAveragePrice() * stock.getQuantity()) + totalPrice;
        stock.setQuantity(stock.getQuantity() + quantity);
        stock.setAveragePrice((int) (totalCost / stock.getQuantity()));
        userStockRepository.save(stock);

        return stockCode + " 매수 성공";
    }

    @PostMapping("/sell")
    @Transactional
    public String sellStock(@RequestParam Long userId, @RequestParam String stockCode, @RequestParam int quantity) {
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("유저 없음"));
        UserStock stock = userStockRepository.findByUserIdAndStockCode(userId, stockCode)
                .orElseThrow(() -> new RuntimeException("보유 주식 없음"));

        if (stock.getQuantity() < quantity)
            return "수량 부족";

        int currentPrice = getCurrentStockPrice(stockCode, user.getTurn());
        long totalPrice = (long) currentPrice * quantity;

        user.setBalance(user.getBalance() + totalPrice);

        // 💡 주식을 팔았으므로 무지성 스킵 카운트 0으로 초기화
        user.setSkipCount(0);

        stock.setQuantity(stock.getQuantity() - quantity);
        if (stock.getQuantity() == 0)
            userStockRepository.delete(stock);
        else
            userStockRepository.save(stock);

        userRepository.save(user);

        // 🏆 10억 달성 시 게임 클리어 리턴
        if (user.getBalance() >= 1000000000L) {
            return "GAME_CLEAR: 10억 달성! 게임을 클리어했습니다!";
        }

        return stockCode + " 매도 성공";
    }

    @PostMapping("/next-turn")
    @Transactional
    public String nextTurn(@RequestParam Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("유저 없음"));

        // 💡 아무것도 안하고 턴을 넘겼으므로 스킵 카운트 +1
        user.setSkipCount(user.getSkipCount() + 1);

        // 🚨 5번 연속 스킵 시 게임 오버 리턴
        if (user.getSkipCount() >= 5) {
            return "GAME_OVER: 5턴 연속 아무 행동도 하지 않아 파산했습니다.";
        }

        user.setTurn(user.getTurn() + 1);
        userRepository.save(user);
        return "턴 전환 완료";
    }

    @GetMapping("/user-info")
    public User getUserInfo(@RequestParam Long userId) {
        return userRepository.findById(userId).orElseThrow(() -> new RuntimeException("유저 없음"));
    }

    @GetMapping("/my-stocks")
    public List<UserStock> getUserStocks(@RequestParam Long userId) {
        return userStockRepository.findAllByUserId(userId);
    }
}